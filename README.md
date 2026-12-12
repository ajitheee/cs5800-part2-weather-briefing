# Weather Briefing · CS5800 Part 2

Weather Briefing is a separate distributed application for requesting short, model-based weather summaries before walking or cycling. Search for a place to see its current temperature, wind and recent precipitation, plus the local day's forecast low, high, and expected rain and showers. The worker retrieves the forecast from Open-Meteo and applies activity-specific advice.

## Run locally

Use JDK 21–24 with the Gradle wrapper. Open this folder in IntelliJ as a Gradle project. The full distributed run requires a RabbitMQ broker. If Docker Compose is available, run `docker compose up -d` from this folder and wait for the broker to start. The Compose setup binds the broker and management console to loopback. An existing broker may be configured with `AMQP_URL` in both process environments.

In two terminals, start the API with `.\gradlew.bat runApi` and the worker with `.\gradlew.bat runWorker`. On macOS or Linux use `./gradlew`. The API defaults to loopback port 8088. Set `WEATHER_PORT` for another port.

Open `http://127.0.0.1:8088/` to request a briefing in the browser. Search for a city, town, or postal code and select the matching place. Then choose Walking or Cycling and submit. Place search resolves the coordinates used by the briefing API. [Open-Meteo Geocoding API](https://open-meteo.com/en/docs/geocoding-api)

The Windows demo also runs with the official RabbitMQ binary and portable Erlang, with the broker listener bound to loopback. Start the broker before starting either Gradle process. [RabbitMQ manual installation on Windows](https://www.rabbitmq.com/docs/4.2/install-windows-manual)

```powershell
$api = 'http://127.0.0.1:8088'
$briefing = Invoke-RestMethod "$api/api/briefings" -Method Post -ContentType application/json -Body (@{
  latitude = 34.05
  longitude = -118.25
  activity = 'CYCLING'
} | ConvertTo-Json)
Invoke-RestMethod "$api/api/briefings/$($briefing.id)"
```

The POST responds with `202`, a briefing ID and a status URL in the Location header. Repeat the GET if the result is still `QUEUED`. A `READY` result contains weather and advice. `FAILED` indicates weather could not be retrieved. Run `.\gradlew.bat test` for the repeatable tests.

## Architecture and use cases

The API validates the request and owns briefing status. A separate worker owns the public API call and the advice rules. The broker allows the API to accept a request before the public API responds and lets multiple workers consume from the same job queue.

```mermaid
sequenceDiagram
    actor Client
    participant API as REST API
    participant MQ as RabbitMQ
    participant Worker
    participant Weather as Open-Meteo
    Client->>API: POST /api/briefings
    API->>MQ: Publish persisted job with UUID
    MQ-->>API: Publisher confirmation
    API-->>Client: 202 and status URL
    MQ->>Worker: Deliver job
    Worker->>Weather: GET current conditions
    Weather-->>Worker: Weather values
    Worker->>MQ: Publish and confirm result
    Worker->>MQ: Acknowledge job
    MQ->>API: Deliver result
    API->>API: Apply first terminal result
    Client->>API: GET status URL
    API-->>Client: READY or FAILED result
```

This local version uses one API process and an in-memory status repository. Restarting the API clears its status data. Multiple workers can consume from the jobs queue. Publisher confirmations and manual acknowledgements support broker redelivery. The first terminal result wins if a result is delivered twice. Handling retries durably across repeated broker or process failures remains future work.

## UML class diagram

```mermaid
classDiagram
    BriefingHttp --> BriefingService
    BriefingService --> BriefingRepository
    BriefingService --> Publisher
    ApiMain --> RabbitBroker
    WorkerMain --> RabbitBroker
    WorkerMain --> GenerateBriefing
    GenerateBriefing --> WeatherSource
    GenerateBriefing --> ActivityAdvice
    WeatherSource <|.. OpenMeteoAdapter
    WeatherSource <|.. RetryingWeatherSource
    RetryingWeatherSource --> WeatherSource : delegates
```

## Patterns in use

| Pattern | Code | Role |
|---|---|---|
| Facade | `BriefingService` | Presents submission and lookup as application operations. |
| Repository | `BriefingRepository` | Isolates status storage and atomic completion. |
| Adapter | `OpenMeteoAdapter`, `RabbitBroker` | Converts upstream HTTP and AMQP to application data and operations. |
| Decorator | `RetryingWeatherSource` | Adds one retry without changing callers of the weather port. |
| Strategy | `ActivityAdvice` | Chooses walking- or cycling-specific advice. |
| Command | `GenerateBriefing` | Encapsulates one unit of queued work and its execution. |
| Producer–Consumer | `ApiMain`, `WorkerMain`, job and result queues | Decouples HTTP intake, weather work, and result delivery. |

Sources are the [Open-Meteo Forecast API documentation](https://open-meteo.com/en/docs) and [RabbitMQ Java work queues guide](https://www.rabbitmq.com/tutorials/tutorial-two-java).

## Verification

The HTTP acceptance test submits a briefing, verifies the queued response, processes a job using an HTTP weather fixture, and polls the completed briefing. It uses an in-process queue so it can run without RabbitMQ. Separate tests cover broker-unavailable responses, invalid coordinates, redelivery, provider failures and walking advice.

With RabbitMQ, the API and the worker running, run `.\scripts\smoke.ps1` in PowerShell. It checks the browser page, then submits live Walking and Cycling briefings and checks that both reach `READY` with weather and advice. This passed locally with RabbitMQ 4.2.9 and live Open-Meteo responses.

### Load and outage checks

| Check | Observed result |
|---|---|
| 8 simultaneous requests with live Open-Meteo | 8 reached `READY` with distinct IDs. The last result arrived in about 0.80 seconds. |
| 48 simultaneous requests using a local provider fixture and a separate RabbitMQ node | 48 reached `READY` with distinct IDs. The last result arrived in about 3.66 seconds. |
| Provider fixture returns HTTP 503 | The worker tried twice and recorded `FAILED`. The browser displayed “Weather data is temporarily unavailable.” |
| Test RabbitMQ node stops during operation | The corrected API returned HTTP 503. The browser displayed “The message broker is temporarily unavailable.” |
| RabbitMQ comes back | The API and worker reconnected, four concurrent requests reached `READY`, and a browser request displayed its result. |

For local fault tests, set `WEATHER_API_URL` on the worker to a fixture endpoint. The default remains the live Open-Meteo forecast endpoint.

## Request flow and refactoring

The first implementation exposed the briefing workflow through REST and required callers to issue separate requests to submit and poll. The browser now encapsulates that sequence using the Location header from the POST response. It renders the same result contract as an API client, and the worker still owns all weather and advice logic. The new live smoke check exercises the deployed boundary with both choices, while fixture tests can run without RabbitMQ or network access.

## Part 2 recording outline

- **0:00–1:00** Introduce the weather briefing use case and why weather retrieval runs in a separate worker.
- **1:00–3:00** Search for Springfield and choose a specific city from the results. Request a walking briefing and switch to cycling. Show current temperature and wind, today's local high and low, the rain forecast, and activity-specific advice.
- **3:00–6:30** Follow one request through `BriefingHttp`, `BriefingService`, the RabbitMQ jobs queue, `WorkerMain`, the Open-Meteo adapter, the results queue, and the status GET. Use the sequence diagram and pattern table to explain why the API and worker run separately.
- **6:30–8:30** Show the Gradle report and run `scripts/smoke.ps1` against the running system. Show the load and outage results and explain the distinct messages for a failed weather provider and an unavailable broker.

## Development process and AI assistance

I directed the features and reviewed the browser demos. I asked to replace coordinate entry with place-name search and to make the results useful for planning by showing the local day's high, low, and rain forecast. AI helped implement the REST API, RabbitMQ worker, browser interface, tests, and documentation, and helped run the local integration and outage checks.

Examples of my development requests, paraphrased:

- Get RabbitMQ running and test the weather briefing from the browser through the full distributed flow.
- Submit simultaneous requests and check what the site displays when RabbitMQ or the weather provider is unavailable.
- Let people search by place name and show whether rain is forecast, alongside today's lowest and highest temperatures.
