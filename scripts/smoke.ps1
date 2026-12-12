param([uri]$BaseUrl = 'http://127.0.0.1:8088')

$ErrorActionPreference = 'Stop'

function Request-Briefing([string]$Activity) {
    $reply = Invoke-WebRequest -Uri ([uri]::new($BaseUrl, '/api/briefings')) -Method Post -ContentType 'application/json' -Body (@{
            latitude = 34.05
            longitude = -118.25
            activity = $Activity
        } | ConvertTo-Json) -TimeoutSec 8
    if ($reply.StatusCode -ne 202) { throw "Expected 202 for $Activity." }

    $location = [uri]::new($BaseUrl, [string]($reply.Headers['Location'] | Select-Object -First 1))
    $queued = $reply.Content | ConvertFrom-Json
    if ($queued.status -ne 'QUEUED') { throw "Expected a queued response for $Activity." }

    $deadline = [datetime]::UtcNow.AddSeconds(35)
    do {
        $briefing = Invoke-RestMethod -Uri $location -TimeoutSec 8
        if ($briefing.id -ne $queued.id) { throw "Briefing ID mismatch for $Activity." }
        if ($briefing.status -eq 'FAILED') { throw "$Activity failed. $($briefing.error)" }
        if ($briefing.status -eq 'READY') {
            if ($null -eq $briefing.weather.temperatureC -or $null -eq $briefing.weather.windKmh -or
                $null -eq $briefing.weather.precipitationMm -or !$briefing.weather.modelTimeUtc -or
                !$briefing.weather.today.date -or !$briefing.weather.today.timezone -or
                $null -eq $briefing.weather.today.lowC -or $null -eq $briefing.weather.today.highC -or
                $null -eq $briefing.weather.today.rainMm -or !$briefing.advice) {
                throw "Incomplete result for $Activity."
            }
            return [pscustomobject]@{Activity = $Activity; Status = $briefing.status; BriefingId = $briefing.id}
        }
        Start-Sleep -Milliseconds 500
    } while ([datetime]::UtcNow -lt $deadline)
    throw "Timed out waiting for $Activity."
}

$health = Invoke-RestMethod -Uri ([uri]::new($BaseUrl, '/health')) -TimeoutSec 8
if ($health.status -ne 'UP') { throw 'Weather Briefing API is not up.' }
$page = Invoke-WebRequest -Uri $BaseUrl -TimeoutSec 8
if ($page.StatusCode -ne 200 -or $page.Content -notmatch '<title>Weather Briefing</title>') {
    throw 'Browser page was not served.'
}

Request-Briefing 'WALKING'
Request-Briefing 'CYCLING'
