# Dot-source in the shell that starts the backend. Only local test data should be used.
if (!$env:BRIDGE_DEMO_TOKEN) { $env:BRIDGE_DEMO_TOKEN = 'local-demo-only' }
foreach ($channel in 'OA','FINANCE','MESSAGE') {
    $endpoint = 'http://127.0.0.1:18770/' + $channel.ToLowerInvariant()
    [Environment]::SetEnvironmentVariable("BRIDGE_ENDPOINTS_${channel}_URL",$endpoint,'Process')
    [Environment]::SetEnvironmentVariable("BRIDGE_ENDPOINTS_${channel}_TOKEN",$env:BRIDGE_DEMO_TOKEN,'Process')
}
