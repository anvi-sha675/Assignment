# Starts Sanchay LOS on the console. Needs only Java 21+ and MySQL: no web server, no frontend.
#   powershell -ExecutionPolicy Bypass -File backend\scripts\windows\run-console.ps1 [--no-color] [--no-utilities]
# Run it in a real terminal window (Windows Terminal / PowerShell) so passwords are hidden while you type.
# The first run builds the jar (mvnw package) and creates the database tables (Flyway).
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'LosEnv.ps1')

$null = Import-LosEnv
Assert-Java
Assert-Database
$jar = Build-IfMissing 'backend\loan-console\target\sanchay-los-console.jar'
Set-Location $script:Root
& java -jar $jar @args
exit $LASTEXITCODE
