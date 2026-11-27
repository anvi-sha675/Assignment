# starts the console (needs java 21+ and mysql), builds the jar on first run
# usage: powershell -ExecutionPolicy Bypass -File scripts\windows\run-console.ps1 [--no-color] [--no-utilities]
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'LosEnv.ps1')

$null = Import-LosEnv
Assert-Java
Assert-Database
$jar = Build-IfMissing 'loan-console\target\sanchay-los-console.jar'
Set-Location $script:Root
& java '-Djdk.console=java.base' -jar $jar @args
exit $LASTEXITCODE
