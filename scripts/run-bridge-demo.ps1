param([switch]$KeepRunning, [switch]$SkipBuild, [int]$Port = 18771)
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
if (!$SkipBuild) {
    .\mvnw.cmd -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw 'Maven package failed' }
}
$jar = Get-ChildItem target -Filter 'enterprise-ai-agent-*.jar' | Select-Object -First 1
if (!$jar) { throw 'Build the application first.' }
foreach ($check in @($Port,18770)) {
    if (Get-NetTCPConnection -LocalPort $check -State Listen -ErrorAction SilentlyContinue) {
        throw "Port $check is already in use"
    }
}
$tag = 'bridge-' + [guid]::NewGuid().ToString('N').Substring(0,10)
$dir = "target/$tag"
New-Item -ItemType Directory -Path $dir | Out-Null
$env:BRIDGE_TEST_DB_PASSWORD = [guid]::NewGuid().ToString('N')
$env:MYSQL_ROOT_PASSWORD = $env:BRIDGE_TEST_DB_PASSWORD
$env:BRIDGE_DEMO_TOKEN = [guid]::NewGuid().ToString('N')
. ./scripts/bridge-local.ps1
$container = $null
$receiver = $null
$app = $null
try {
    $container = docker run --rm -d --name $tag -p 127.0.0.1::3306 -e MYSQL_ROOT_PASSWORD -e MYSQL_DATABASE=sandbox mysql:8.4
    if ($LASTEXITCODE -ne 0 -or $container -notmatch '^[a-f0-9]{64}$') { throw 'MySQL container failed' }
    $dbPort = (docker port $container 3306/tcp).Split(':')[-1]
    $env:BRIDGE_TEST_DB_URL = "jdbc:mysql://127.0.0.1:$dbPort/sandbox?serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true"
    for ($i=0; $i -lt 60; $i++) {
        docker exec $container mysqladmin ping -h 127.0.0.1 --silent *> $null
        if ($LASTEXITCODE -eq 0) { break }
        Start-Sleep -Seconds 1
    }
    if ($i -ge 60) { throw 'Database did not start' }
    $receiver = Start-Process python -ArgumentList "scripts/bridge_demo.py --fail-first --database $dir/receipts.sqlite" -WindowStyle Hidden -PassThru -RedirectStandardError "$dir/http.log" -RedirectStandardOutput "$dir/receiver.log"
    $env:SPRING_DATASOURCE_PASSWORD = $env:BRIDGE_TEST_DB_PASSWORD
    $app = Start-Process java -ArgumentList "-Xmx512m -jar target/$($jar.Name) --spring.profiles.active=bridge-sandbox --server.port=$Port --spring.datasource.url=$env:BRIDGE_TEST_DB_URL --spring.datasource.username=root --hr.sync.enabled=false" -WindowStyle Hidden -PassThru -RedirectStandardOutput "$dir/app.log" -RedirectStandardError "$dir/java.err"
    for ($i=0; $i -lt 75; $i++) {
        if ($app.HasExited -or $receiver.HasExited) { throw "Service stopped. Check $dir" }
        try {
            $health = Invoke-RestMethod "http://127.0.0.1:$Port/api/enterprise/health" -TimeoutSec 2
            if ($health.status -eq 'UP') { break }
        } catch {}
        Start-Sleep -Seconds 1
    }
    if ($i -ge 75) { throw "Startup timeout. Check $dir" }
    python scripts/check_bridge.py --port $Port --database "$dir/receipts.sqlite"
    if ($LASTEXITCODE -ne 0) { throw "Delivery check failed. Check $dir" }
    Write-Host "Verified. Logs and receipts in $dir"
    if ($KeepRunning) { Read-Host "API http://127.0.0.1:$Port/api - press Enter to stop" }
} finally {
    foreach ($process in @($app,$receiver)) {
        if ($process -and !$process.HasExited) { $process.Kill(); $process.WaitForExit() }
    }
    if ($container -match '^[a-f0-9]{64}$') { docker stop $container | Out-Null }
}
