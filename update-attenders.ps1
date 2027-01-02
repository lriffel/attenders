#Requires -Version 5.1
# Pull latest main, rebuild the Docker server, load rosters if needed,
# and install dist\attenders.apk on a running Android emulator.

$ErrorActionPreference = 'Continue'
Set-Location -LiteralPath $PSScriptRoot

$failed = New-Object System.Collections.Generic.List[string]
$healthText = 'not checked'
$apkText = 'not installed'

function Add-FailedStep {
    param([string]$Step)
    if (-not $failed.Contains($Step)) {
        [void]$failed.Add($Step)
    }
}

function Write-Step {
    param([string]$Message)
    Write-Host ""
    Write-Host $Message
}

function Find-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd -and $cmd.Source) {
        return $cmd.Source
    }
    $roots = @()
    if ($env:LOCALAPPDATA) {
        $roots += (Join-Path $env:LOCALAPPDATA 'Android\Sdk')
    }
    if ($env:ANDROID_HOME) {
        $roots += $env:ANDROID_HOME
    }
    if ($env:ANDROID_SDK_ROOT) {
        $roots += $env:ANDROID_SDK_ROOT
    }
    foreach ($root in $roots) {
        $path = Join-Path $root 'platform-tools\adb.exe'
        if (Test-Path -LiteralPath $path) {
            return $path
        }
    }
    return $null
}

function Get-HealthBody {
    try {
        $response = Invoke-WebRequest -Uri 'http://127.0.0.1:8080/api/health' -UseBasicParsing -TimeoutSec 5
        if ($response.StatusCode -eq 200) {
            return [string]$response.Content
        }
    } catch {
        return $null
    }
    return $null
}

Write-Host "Attenders update"
Write-Host "Project folder: $PSScriptRoot"

# --- Git: latest main only. Do not merge an open pull request. ---
Write-Step "Checking git main..."

$git = Get-Command git -ErrorAction SilentlyContinue
if (-not $git) {
    Write-Host "git was not found. Install Git for Windows, then run this script again."
    Add-FailedStep 'git'
} else {
    git rev-parse --is-inside-work-tree 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Write-Host "This folder is not a git repository, so main cannot be pulled."
        Add-FailedStep 'git'
    } else {
        $dirty = git status --porcelain --untracked-files=no
        if ($dirty) {
            Write-Host "Tracked files have local changes. Commit or undo them, then run this script again."
            $dirty | ForEach-Object { Write-Host $_ }
            Add-FailedStep 'git'
        } else {
            git fetch origin main
            if ($LASTEXITCODE -ne 0) {
                Write-Host "Could not fetch origin/main."
                Add-FailedStep 'git'
            } else {
                $branch = (git rev-parse --abbrev-ref HEAD).Trim()
                if ($branch -ne 'main') {
                    Write-Host "Currently on '$branch'. Switching to main. Open pull requests are not merged."
                    git checkout main
                    if ($LASTEXITCODE -ne 0) {
                        Write-Host "Could not switch to main."
                        Add-FailedStep 'git'
                    }
                }

                if (-not $failed.Contains('git')) {
                    $behindText = (git rev-list --count 'HEAD..origin/main').Trim()
                    $behind = 0
                    [void][int]::TryParse($behindText, [ref]$behind)
                    if ($behind -gt 0) {
                        Write-Host "main is behind origin/main by $behind commit(s). Pulling..."
                        git pull --ff-only origin main
                        if ($LASTEXITCODE -ne 0) {
                            Write-Host "git pull failed. main was not updated."
                            Add-FailedStep 'git pull'
                        } else {
                            Write-Host "Pulled latest main."
                        }
                    } else {
                        Write-Host "main is already up to date."
                    }
                }
            }
        }
    }
}

# --- Docker: stop if running, rebuild, start ---
Write-Step "Rebuilding the Docker attendance server..."

$docker = Get-Command docker -ErrorAction SilentlyContinue
if (-not $docker) {
    Write-Host "docker was not found. Start Docker Desktop, then run this script again."
    Add-FailedStep 'docker'
} else {
    docker info 1>$null 2>$null
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Docker is not running. Start Docker Desktop, then run this script again."
        Add-FailedStep 'docker'
    } else {
        $running = (docker inspect -f '{{.State.Running}}' attenders 2>$null)
        if ($running -eq 'true') {
            Write-Host "Stopping the running attendance server..."
            docker compose down
            if ($LASTEXITCODE -ne 0) {
                Write-Host "Could not stop the attendance server."
                Add-FailedStep 'docker stop'
            }
        } else {
            Write-Host "The attendance server is not running."
        }

        Write-Host "Building and starting the attendance server..."
        docker compose up -d --build
        if ($LASTEXITCODE -ne 0) {
            Write-Host "docker compose up -d --build failed."
            Add-FailedStep 'docker rebuild'
        } else {
            $healthy = $false
            for ($i = 0; $i -lt 30; $i++) {
                $body = Get-HealthBody
                if ($body -and $body -match '"ok"\s*:\s*true') {
                    $healthy = $true
                    $healthText = 'ok'
                    break
                }
                Start-Sleep -Seconds 2
            }
            if (-not $healthy) {
                $healthText = 'failed'
                Write-Host "The server did not become healthy on port 8080."
                Add-FailedStep 'server health'
            } else {
                Write-Host "Server health: ok"
            }
        }
    }
}

# --- Rosters: load-rosters adds missing names and does not wipe attendance. ---
Write-Step "Loading roster names if the server is ready..."

if ($failed.Contains('docker') -or $failed.Contains('docker rebuild') -or $failed.Contains('server health')) {
    Write-Host "Skipping roster load because the server is not ready."
    Add-FailedStep 'roster load'
} else {
    Write-Host "Loading FLBC and MBBC roster names. Recorded attendance is kept."
    docker compose exec -T attenders python -m app.cli load-rosters
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Roster load failed."
        Add-FailedStep 'roster load'
    } else {
        Write-Host "Roster load finished."
    }
}

# --- APK: install only on a running emulator ---
Write-Step "Checking for a running Android emulator..."

$apkPath = Join-Path $PSScriptRoot 'dist\attenders.apk'
$adbPath = Find-Adb
if (-not $adbPath) {
    Write-Host "adb is not available. No emulator install was attempted."
    $apkText = 'not installed (adb is not available)'
} elseif (-not (Test-Path -LiteralPath $apkPath)) {
    Write-Host "dist\attenders.apk was not found."
    $apkText = 'not installed (APK file missing)'
    Add-FailedStep 'apk install'
} else {
    $deviceLines = & $adbPath devices 2>$null
    $emulators = @()
    foreach ($line in $deviceLines) {
        if ($line -match '^(emulator-\S+)\s+device\s*$') {
            $emulators += $Matches[1]
        }
    }

    if ($emulators.Count -eq 0) {
        Write-Host "No Android emulator is running. Continuing without installing the APK."
        $apkText = 'not installed (no emulator running)'
    } else {
        $installedAny = $false
        $installFailed = $false
        foreach ($serial in $emulators) {
            Write-Host "Installing dist\attenders.apk on $serial..."
            & $adbPath -s $serial install -r $apkPath
            if ($LASTEXITCODE -ne 0) {
                Write-Host "APK install failed on $serial."
                $installFailed = $true
            } else {
                $installedAny = $true
            }
        }
        if ($installFailed) {
            Add-FailedStep 'apk install'
            if ($installedAny) {
                $apkText = 'partially installed'
            } else {
                $apkText = 'not installed (install failed)'
            }
        } else {
            $apkText = 'yes'
            Write-Host "APK installed."
        }
    }
}

if ($healthText -eq 'not checked') {
    $body = Get-HealthBody
    if ($body -and $body -match '"ok"\s*:\s*true') {
        $healthText = 'ok'
    } elseif ($failed.Contains('docker') -or $failed.Contains('docker rebuild')) {
        $healthText = 'failed'
    } else {
        $healthText = 'failed'
        Add-FailedStep 'server health'
    }
}

Write-Host ""
Write-Host "Result"
Write-Host "------"
Write-Host "Server health: $healthText"
Write-Host "APK installed: $apkText"
if ($failed.Count -eq 0) {
    Write-Host "Failed steps: none"
    exit 0
}

Write-Host ("Failed steps: " + ($failed -join ', '))
exit 1
