# Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
# Licensed under the Apache License, Version 2.0 (the "License");
# Copies built crowdos-web static assets into mobile/capacitor/www cleanly.

[CmdletBinding()]
param(
    [string]$SourceDir = $env:CROWDOS_WEB_DIST
)

$ErrorActionPreference = 'Stop'

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$CapDir = (Resolve-Path (Join-Path $ScriptDir '..')).Path
$DefaultDist = Join-Path $CapDir '..\..\crowdos-web\dist'
$FallbackStatic = Join-Path $CapDir '..\..\crowdos-server\src\main\resources\static'
$TargetDir = Join-Path $CapDir 'www'

if ([string]::IsNullOrWhiteSpace($SourceDir)) {
    if ((Test-Path $DefaultDist) -and (Test-Path (Join-Path $DefaultDist 'index.html'))) {
        $SourceDir = (Resolve-Path $DefaultDist).Path
    } elseif ((Test-Path $FallbackStatic) -and (Test-Path (Join-Path $FallbackStatic 'index.html'))) {
        $SourceDir = (Resolve-Path $FallbackStatic).Path
    } else {
        Write-Error @"
[CrowdOS Capacitor] Built frontend assets not found.
  Checked: $DefaultDist
  Checked: $FallbackStatic
  Build crowdos-web first:
    cd ..\..\crowdos-web; npm ci; npx vite build --outDir dist
"@
        exit 1
    }
}

$IndexFile = Join-Path $SourceDir 'index.html'
if (-not (Test-Path $IndexFile)) {
    Write-Error "[CrowdOS Capacitor] Source directory '$SourceDir' does not contain index.html"
    exit 1
}

Write-Host "[CrowdOS Capacitor] Syncing web assets from: $SourceDir"
if (Test-Path $TargetDir) {
    Remove-Item -Path $TargetDir -Recurse -Force
}
New-Item -ItemType Directory -Path $TargetDir -Force | Out-Null
Copy-Item -Path (Join-Path $SourceDir '*') -Destination $TargetDir -Recurse -Force

Write-Host "[CrowdOS Capacitor] Synced cleanly into: $TargetDir"
Write-Host "[CrowdOS Capacitor] Next step: npx cap sync"
