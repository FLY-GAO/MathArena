# 只读检查日常后端。按容器启动时间计算观察窗口，自动重启也判为失败。
param([ValidateRange(0,86400)][int]$MinimumUptimeSeconds = 0)
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $id = docker compose ps --quiet app
    if ($LASTEXITCODE -or !$id) { throw 'app is not running' }
    $port = docker compose port web 80
    if ($LASTEXITCODE -or $port -notmatch '^127\.0\.0\.1:\d+$') { throw 'unexpected web binding' }
    $version = docker compose exec -T app sh -ec 'grep "^JAVA_VERSION=" "$JAVA_HOME/release"'
    if ($LASTEXITCODE -or $version -notmatch '^JAVA_VERSION="21\.') { throw 'expected Java 21 runtime' }
    Write-Output "$version app=$id"
    do {
        $state = docker inspect --format '{{.State.StartedAt}} {{.State.Health.Status}} {{.RestartCount}}' $id
        if ($LASTEXITCODE -or $state -notmatch '^(\S+) healthy 0$') { throw "unhealthy or restarted app: $state" }
        $start = [DateTimeOffset]::Parse($Matches[1])
        $uptime = [math]::Floor(([DateTimeOffset]::UtcNow - $start).TotalSeconds)
        if ($uptime -lt -10) { throw 'check host clock' }
        $ready = curl.exe --noproxy '*' --max-time 8 -fsS "http://$port/health/ready" | ConvertFrom-Json
        if ($LASTEXITCODE -or $ready.status -ne 'READY' -or $ready.mysql -ne 'UP' -or
            $ready.redis -ne 'UP' -or $ready.rabbit -ne 'UP') { throw 'dependencies not ready' }
        $cfg = curl.exe --noproxy '*' --max-time 8 -fsS "http://$port/api/v1/auth/config" | ConvertFrom-Json
        if ($LASTEXITCODE -or $cfg.code -ne 'OK') { throw 'auth endpoint not ready' }
        Write-Output "$([DateTimeOffset]::UtcNow.ToString('o')) uptime=$uptime restarts=0 READY auth=OK"
        if ($uptime -ge $MinimumUptimeSeconds) { break }
        Start-Sleep -Seconds ([math]::Min(30, $MinimumUptimeSeconds - $uptime))
    } while ($true)
    $login = curl.exe --noproxy '*' --max-time 8 -fsS "http://$port/login"
    if ($LASTEXITCODE -or ($login -join ' ') -notmatch '/assets/[a-zA-Z0-9_.-]+\.js') { throw 'login page missing bundle' }
    $asset = $Matches[0]
    curl.exe --noproxy '*' --max-time 8 -fsS -o NUL "http://$port$asset"
    if ($LASTEXITCODE) { throw 'missing JS asset' }
    Write-Output 'PASS login page, JS asset, auth config, health and uptime'
} finally {
    Pop-Location
}
