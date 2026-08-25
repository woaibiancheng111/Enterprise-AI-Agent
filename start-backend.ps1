# 启动后端脚本：自动设置 JWT_SECRET 并启动 Spring Boot
# 用法：.\start-backend.ps1
# 日志输出到 backend.log

# 从 .env 读取 JWT_SECRET（如果存在）
$envFile = Join-Path $PSScriptRoot ".env"
if (Test-Path $envFile) {
    $line = Get-Content $envFile | Where-Object { $_ -match '^JWT_SECRET=' } | Select-Object -First 1
    if ($line) {
        $env:JWT_SECRET = $line -replace '^JWT_SECRET=', ''
    }
}

# 如果 .env 里没有，用默认值
if (-not $env:JWT_SECRET) {
    $env:JWT_SECRET = ':=@>\;J8UHfxRcd[bjCYp?OgI5TeAhG6PS_mNwWo'
}

Write-Host "JWT_SECRET 已设置 (长度: $($env:JWT_SECRET.Length))"
Write-Host "启动后端，日志写入 backend.log ..."

Set-Location $PSScriptRoot
./mvnw.cmd spring-boot:run > backend.log 2>&1