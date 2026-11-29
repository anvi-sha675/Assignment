# Shared helpers for run-backend.ps1 / run-console.ps1 (Windows PowerShell 5.1+).
# Loads settings from .env (KEY=VALUE) or, if that is missing, .env.local.sh (export KEY="VALUE")
# into this PowerShell process only. Nothing is printed, so secrets stay off the screen.

# repository root: .env lives here and the app runs from here, so ./data and ./docs/evidence resolve as before
$script:Root = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
$script:Backend = Join-Path $script:Root 'backend'

function Import-LosEnv {
    $candidates = @('.env', '.env.local.sh') | ForEach-Object { Join-Path $script:Root $_ }
    $file = $candidates | Where-Object { Test-Path $_ } | Select-Object -First 1
    if (-not $file) {
        throw "No settings file. Copy .env.example to .env in $script:Root and fill in DB_URL, DB_USER, DB_PASSWORD."
    }
    foreach ($line in Get-Content -LiteralPath $file) {
        $t = $line.Trim()
        if ($t -eq '' -or $t.StartsWith('#')) { continue }
        if ($t.StartsWith('export ')) { $t = $t.Substring(7).Trim() }
        $eq = $t.IndexOf('=')
        if ($eq -lt 1) { continue }
        $key = $t.Substring(0, $eq).Trim()
        $value = $t.Substring($eq + 1).Trim()
        if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        # a value already set in the session wins, so one-off overrides work: $env:PORT = '8090'
        if (-not [Environment]::GetEnvironmentVariable($key, 'Process')) {
            [Environment]::SetEnvironmentVariable($key, $value, 'Process')
        }
    }
    return (Split-Path $file -Leaf)
}

function Assert-Java {
    $java = Get-Command java -ErrorAction SilentlyContinue
    if (-not $java) { throw 'Java not found. Install JDK 21 or newer and make sure java is on PATH.' }
    # java prints its version on stderr; let cmd merge it so PowerShell 5.1 does not treat it as an error
    $v = [string](cmd /c "java -version 2>&1" | Select-Object -First 1)
    if ($v -match '"(\d+)') {
        if ([int]$Matches[1] -lt 21) { throw "Java 21+ required, found: $v" }
    }
}

function Assert-Database {
    $url = $env:DB_URL
    if (-not $url) { $url = 'jdbc:mysql://localhost:3306/los' }
    if ($url -match '//([^:/?]+)(?::(\d+))?') {
        $dbHost = $Matches[1]
        $port = 3306
        if ($Matches[2]) { $port = [int]$Matches[2] }
        $ok = $false
        try {
            $c = New-Object System.Net.Sockets.TcpClient
            $ok = $c.ConnectAsync($dbHost, $port).Wait(3000) -and $c.Connected
            $c.Close()
        } catch { $ok = $false }
        if (-not $ok) {
            throw "MySQL is not reachable at ${dbHost}:${port}. Start MySQL first (see README, 'Run on Windows')."
        }
    }
}

function Build-IfMissing([string]$jar, [string[]]$mavenArgs = @()) {
    $path = Join-Path $script:Root $jar
    if (-not (Test-Path $path)) {
        Write-Host "Building $jar (first run only)..."
        Push-Location $script:Backend
        try {
            & .\mvnw.cmd -q -B -DskipTests @mavenArgs package
            if ($LASTEXITCODE -ne 0) { throw 'Build failed' }
        } finally { Pop-Location }
    }
    return $path
}
