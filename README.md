# Resilient Microservices - Circuit Breaker, Retry, and Chaos Engineering on Kubernetes

Two services, one question: **what actually happens to a client when its dependency fails,
and how much of that can be engineered away?**

`ClientService` calls `BackendService` over REST. `BackendService` can be told, at runtime, to
fail a percentage of requests or add artificial delay. The project runs the same failure
scenarios twice - once through a plain `RestTemplate` with nothing protecting it, once through
a Resilience4j-wrapped client - so the before/after is directly comparable. It then goes one
step further and takes the backend down for real via a Kubernetes-targeted chaos experiment,
to check the resilience patterns hold up against an actual outage and not just a simulated one.

**Stack:** Java 24 · Spring Boot 3.5.7 · Resilience4j 2.3.0 · Docker · Kubernetes (Minikube) ·
Chaos Toolkit (`chaostoolkit-kubernetes`)

---

## Circuit breaker: what actually happened

This is the part worth reading closely - it's a real Chaos Toolkit run against a live
Minikube cluster (`chaos-experiments/journal.json`), not a manual demo. The experiment
(`chaos-experiments/experiment-service-outage.json`) scales `backend-service` to **0
replicas** - an actual outage, not a simulated failure rate - then fires 10 requests at
`ClientService`'s circuit-breaker-wrapped endpoint and inspects the breaker's state after
each one.

| Call | What happened |
|---|---|
| 1 | Backend unreachable - request itself timed out/errored at the probe level |
| 2–5 | Reached the client, which reached for the backend, got nothing, threw `RuntimeException` - breaker still `CLOSED`, tracking failures |
| 6 | 5th failure crossed the 50% threshold over the 5-call minimum window → **breaker flips to `OPEN`**. Response returns instantly with fallback data, `reason: RuntimeException` |
| 7–10 | Breaker stays `OPEN`. Calls are rejected *before* attempting the network hop - `reason: CallNotPermittedException` |

The state query at the end of the run confirms it explicitly:

```json
{
  "state": "OPEN",
  "metrics": {
    "numberOfFailedCalls": 5,
    "numberOfNotPermittedCalls": 4,
    "numberOfSuccessfulCalls": 0,
    "failureRate": "100.00%"
  }
}
```

The distinction between call 6 and call 7 is the entire point of a circuit breaker: call 6
still *tried* to reach the backend and failed. Calls 7–10 never tried - the exception changes
from `RuntimeException` (a real failed call) to `CallNotPermittedException` (the breaker
refusing to even attempt one). That's the backend being protected from a pile-up of retries
against a service that's already down, at the cost of every one of those later requests
getting stale fallback data instead of a real answer, even hypothetically if the backend had
recovered mid-run.

Full sequence, config, and rollback (which scales the backend back to 2 replicas and resets
the breaker) are in `chaos-experiments/experiment-service-outage.json`; the raw run output for
every step above is in `chaos-experiments/journal.json`.

---

## Circuit breaker vs. retry: two different failure assumptions

Both patterns wrap the same `RestTemplate` call in `ResilientBackendClient`, but they encode
opposite assumptions about *why* the backend is failing.

**Circuit breaker** assumes the backend is failing for a while and further calls are wasted
effort - so after the failure rate crosses threshold, it stops calling entirely and fails fast
with a fallback (~5ms instead of waiting out a timeout).

**Retry with exponential backoff + jitter** assumes the failure is transient - a dropped
packet, a momentary GC pause - and that trying again shortly will probably work. With backend
failures at 50%, three attempts (`1 - 0.5³`) push the theoretical success rate to 87.5%; the
observed rate in testing landed close to that, around 80%. The cost is latency: a request that
would have failed in ~50ms instead takes ~4–5s working through backoff (1s → 2s → 4s) before
either succeeding or exhausting retries and falling back.

They're not competing solutions to the same problem - a circuit breaker protects the backend
from load when it's genuinely down; a retry protects the *client's* success rate when the
backend is flaky. Using retry alone against a hard outage just delays the same failure while
hammering a dead service three times instead of once; using a circuit breaker alone against a
flaky-but-mostly-working backend throws away requests that a simple retry would have rescued.
Configuration for both is in `client-service/src/main/resources/application.yaml`.

| | Circuit Breaker | Retry + Backoff |
|---|---|---|
| Assumption | Backend is down / will stay down | Failure is transient |
| Response to failure | Stop calling, fail fast | Try again, later |
| Best case cost | ~5ms (immediate fallback) | ~50ms (single successful call) |
| Worst case cost | Correct requests also get fallback data | ~4–5s before failing anyway |
| Protects | The backend, from overload | The client's success rate |

### CAP framing

Without either pattern, the system is consistency-favoring by accident, not by design: every
response is either real data or an outright failure, and there's no partition tolerance at
all - a network blip between the two services surfaces directly as a client-visible error.
Adding the fallback response is a deliberate move to the other side of CAP: the client now
always gets *an* answer (availability), but that answer may be stale/synthetic during an
outage (consistency sacrificed), and it tolerates the backend being unreachable rather than
propagating that as a hard failure (partition tolerance gained). That trade only makes sense
because the data behind `/api/data` here is a low-stakes thing to get wrong - the same design
choice would be the wrong one for a payments or medical-records service, where stale fallback
data could be actively harmful rather than just slightly out of date.

---

## Baseline (no resilience patterns)

Before either pattern was added, `ClientController`'s `/api/fetch` calls the backend through a
plain `BackendClient` with no protection at all. At a 50% configured failure rate, 10 requests
via `/api/test-multiple?count=10` split roughly 5 failed / 5 succeeded - each failure
propagating straight back to the caller as a 503, and each request blocking for however long
the backend took to respond (up to the full configured delay, tested at 3s). This is the
number the resilience patterns above are measured against.

---

## Endpoints

### Backend Service (`:8080`)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/health` | Health probe, always 200 |
| `GET` | `/api/data` | Main endpoint - applies configured delay/failure rate |
| `POST` | `/api/config/failure-rate?rate=0.5` | Set failure probability (0.0–1.0) |
| `POST` | `/api/config/delay?delayMs=3000` | Set artificial response delay |
| `GET` | `/api/config` | Read current failure rate / delay |

### Client Service (`:8081`) - baseline, no resilience

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/health` | Health probe |
| `GET` | `/api/fetch` | Call backend directly, no protection |
| `GET` | `/api/backend-health` | Check backend reachability |
| `GET` | `/api/test-multiple?count=N` | Fire N unprotected calls, report success/failure split |

### Client Service (`:8081`) - Part B, resilience patterns

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/resilience/circuit-breaker` | Single call through the circuit breaker |
| `GET` | `/api/resilience/retry` | Single call through retry + backoff |
| `GET` | `/api/resilience/test-circuit-breaker-multiple?count=N` | Fire N calls, report success/fallback/failure split and breaker state |
| `GET` | `/api/resilience/circuit-breaker-state` | Current breaker state + metrics |
| `POST` | `/api/resilience/circuit-breaker-reset` | Force breaker back to `CLOSED` |
| `GET` | `/api/resilience/retry-metrics` | Retry attempt counters |

---

## Running it

### Prerequisites
- JDK 24, Maven 3.9+
- Docker Desktop, with a local cluster: Minikube (used for this project), Kind, or Docker
  Desktop's built-in Kubernetes
- Python 3.10+ with `chaostoolkit` and `chaostoolkit-kubernetes` if you want to re-run the
  chaos experiment (`pip install chaostoolkit chaostoolkit-kubernetes`)

### Deploy

```bash
minikube start --driver=docker
# Point the local Docker CLI at Minikube's daemon so the images below land inside the cluster
minikube -p minikube docker-env --shell bash | source /dev/stdin   # bash/zsh
# PowerShell: & minikube -p minikube docker-env --shell powershell | Invoke-Expression

docker build -t backend-service:1.0.0 ./backend-service
docker build -t client-service:1.0.0 ./client-service

kubectl apply -f k8s/backend-deployment.yaml
kubectl apply -f k8s/client-deployment.yaml
kubectl get pods -w
```

Port-forward to reach the services locally (separate terminals):

```bash
kubectl port-forward svc/client-service 8081:8081
kubectl port-forward svc/backend-service 8080:8080
```

### Try the patterns yourself

```bash
# Baseline - no protection, 50% backend failure rate
curl -X POST "http://localhost:8080/api/config/failure-rate?rate=0.5"
curl "http://localhost:8081/api/test-multiple?count=10"

# Circuit breaker - take the backend down completely, watch it open
curl -X POST "http://localhost:8080/api/config/failure-rate?rate=1.0"
curl "http://localhost:8081/api/resilience/test-circuit-breaker-multiple?count=10"
curl "http://localhost:8081/api/resilience/circuit-breaker-state"

# Reset before trying retry
curl -X POST "http://localhost:8080/api/config/failure-rate?rate=0"
curl -X POST "http://localhost:8081/api/resilience/circuit-breaker-reset"

# Retry - transient failures, watch backoff + eventual success
curl -X POST "http://localhost:8080/api/config/failure-rate?rate=0.5"
curl "http://localhost:8081/api/resilience/retry"
```

Watch it happen in real time via `kubectl logs -f deployment/client-service` - the resilience
logger is set to DEBUG (`logging.level.io.github.resilience4j: DEBUG` in
`application.yaml`), so every state transition and retry attempt is visible.

### Re-running the chaos experiment

```bash
cd chaos-experiments
chaos run experiment-service-outage.json
```

This scales `backend-service` to 0 replicas, fires the 10-request sequence from the table
above, checks the breaker state, then rolls back (scales back to 2 replicas, resets the
breaker) automatically - safe to run repeatedly against a live cluster.

---

## Known limitations

- **Chaos experiment covers one failure mode.** Backend-pod-to-zero is a clean total outage; it
  doesn't cover partial degradation, network partition (vs. pod absence), or slow-but-alive
  responses, which behave differently against a circuit breaker tuned on failure *rate* rather
  than latency alone (though `slowCallDurationThreshold` is configured for exactly that case
  and untested here).
- **Retry and circuit breaker aren't combined** on the same call path in this codebase -
  they're demonstrated separately via different endpoints, not stacked (retry-inside-breaker or
  vice versa), which is how you'd actually want them in production to avoid retries
  themselves tripping the breaker faster.
- **No load testing.** Single-request and small-batch (`count=10`) experiments only - the
  "10x more users served" claim in the trade-off analysis is a reasoned estimate from the
  measured per-call latency difference, not a load-tested number.
- **No automated tests.**