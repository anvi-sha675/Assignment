# FOR LATER (UI integration): starts the REST API on http://localhost:$PORT (default 8080).
# The project currently runs on the console (run-console.ps1); the web module builds only with -Pweb.
#   powershell -ExecutionPolicy Bypass -File backend\scripts\windows\run-backend.ps1
# Stop it with Ctrl+C. Settings come from .env (or .env.local.sh); see .env.example.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'LosEnv.ps1')

$from = Import-LosEnv
Assert-Java
Assert-Database
$jar = Build-IfMissing 'backend\loan-web\target\sanchay-los.jar' @('-Pweb', '-DskipFrontend=true')
$port = $env:PORT
if (-not $port) { $port = '8080' }
$springProfile = $env:SPRING_PROFILES_ACTIVE
if (-not $springProfile) { $springProfile = 'dev' }
Write-Host "Settings from $from | profile $springProfile | http://localhost:$port  (Ctrl+C to stop)"
Set-Location $script:Root
& java -jar $jar
exit $LASTEXITCODE
