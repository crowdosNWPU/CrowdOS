<#
.SYNOPSIS
    CrowdOS v1.7.0 Safe Restore Utility for Windows PowerShell 5.1+.

.DESCRIPTION
    Verifies the companion archive .sha256 checksum (if present) and BACKUP_MANIFEST.json
    file-level SHA-256 integrity BEFORE touching the target data directory. Automatically
    moves existing runtime items (crowdos-h2.mv.db, media/, agent-memo.json, server-state.json)
    into a timestamped safety folder (<data-dir>.pre-restore-<UTC-timestamp>) before extracting
    cleanly. Supports -DryRun preview mode.

    IMPORTANT: Stop crowdos-server before executing a live restore so H2 (.mv.db) files
    are not locked or modified concurrently.

.PARAMETER ArchivePath
    Path to the backup archive (.zip) created by backup-crowdos.ps1.

.PARAMETER DataDir
    Target CrowdOS runtime data directory. Default: "./crowdos-runtime-data".

.PARAMETER DryRun
    Verify checksums and manifest integrity and preview restore operations without
    modifying the target directory.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\restore-crowdos.ps1 -ArchivePath .\backups\crowdos-backup-20261225T020000Z.zip -DryRun

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\restore-crowdos.ps1 .\backups\crowdos-backup-20261225T020000Z.zip -DataDir .\crowdos-runtime-data
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [Alias('Archive')]
    [string]$ArchivePath,
    [string]$DataDir = "./crowdos-runtime-data",
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'

$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)

if ([string]::IsNullOrWhiteSpace($ArchivePath)) {
    throw "Parameter -ArchivePath must not be empty."
}
if ([string]::IsNullOrWhiteSpace($DataDir)) {
    throw "Parameter -DataDir must not be empty."
}

function Test-SafeRelativePath {
    param([Parameter(Mandatory = $true)][string]$RelativePath)
    if ([string]::IsNullOrWhiteSpace($RelativePath)) { return $false }
    $normalized = $RelativePath.Replace('\', '/')
    if ($normalized.StartsWith('/') -or $normalized -match '^[A-Za-z]:') { return $false }
    foreach ($seg in ($normalized -split '/')) {
        if ($seg -eq '..') { return $false }
    }
    return $true
}

if ([System.IO.Path]::IsPathRooted($ArchivePath)) {
    $ResolvedArchive = [System.IO.Path]::GetFullPath($ArchivePath)
} else {
    $ResolvedArchive = [System.IO.Path]::GetFullPath((Join-Path (Get-Location).Path $ArchivePath))
}
if ([System.IO.Path]::IsPathRooted($DataDir)) {
    $ResolvedDataDir = [System.IO.Path]::GetFullPath($DataDir)
} else {
    $ResolvedDataDir = [System.IO.Path]::GetFullPath((Join-Path (Get-Location).Path $DataDir))
}

if (-not (Test-Path -LiteralPath $ResolvedArchive -PathType Leaf)) {
    throw "Backup archive not found: $ResolvedArchive"
}

Write-Host "========================================================================" -ForegroundColor Green
Write-Host "  CrowdOS v1.7.0 Restore Utility (Windows PowerShell)" -ForegroundColor Green
Write-Host "  Archive  : $ResolvedArchive"
Write-Host "  Target   : $ResolvedDataDir"
Write-Host "  Mode     : $(if ($DryRun) { 'DRY-RUN (read-only preview)' } else { 'LIVE RESTORE' })"
Write-Host "========================================================================" -ForegroundColor Green
Write-Host "[REMINDER] Ensure crowdos-server is STOPPED before running a live restore:" -ForegroundColor Yellow
Write-Host "           docker compose stop crowdos-server   # or stop your local Java server process" -ForegroundColor Yellow
Write-Host ""

# 1. Verify companion .sha256 checksum if present
$Sha256File = "$ResolvedArchive.sha256"
if (Test-Path -LiteralPath $Sha256File -PathType Leaf) {
    $firstLine = @([System.IO.File]::ReadAllLines($Sha256File, $Utf8NoBom) | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }) | Select-Object -First 1
    if ($null -eq $firstLine -or -not ($firstLine.Trim() -match '^([0-9a-fA-F]{64})\b')) {
        throw "Malformed companion checksum file: $Sha256File"
    }
    $ExpectedArchiveSha = $Matches[1].ToLowerInvariant()
    $ActualArchiveSha = (Get-FileHash -LiteralPath $ResolvedArchive -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($ActualArchiveSha -ne $ExpectedArchiveSha) {
        throw "Archive SHA-256 mismatch! Refusing to restore. Expected=$ExpectedArchiveSha Actual=$ActualArchiveSha"
    }
    Write-Host "[VERIFY] Archive SHA-256 verified OK ($($ActualArchiveSha.Substring(0, 16))...)" -ForegroundColor Green
} else {
    Write-Host "[WARN] Companion checksum file not found ($Sha256File); proceeding with BACKUP_MANIFEST.json verification." -ForegroundColor Yellow
}

# 2. Extract into isolated staging folder with Zip Slip protection
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$StagingDir = Join-Path ([System.IO.Path]::GetTempPath()) ("crowdos-restore-stage-" + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $StagingDir -Force | Out-Null

try {
    $StagingFull = [System.IO.Path]::GetFullPath($StagingDir).TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
    $archive = [System.IO.Compression.ZipFile]::OpenRead($ResolvedArchive)
    try {
        foreach ($entry in $archive.Entries) {
            $entryNorm = $entry.FullName.Replace('\', '/')
            if (-not (Test-SafeRelativePath -RelativePath $entryNorm.TrimEnd('/'))) {
                throw "Unsafe ZIP entry path detected: $($entry.FullName)"
            }
            $destPath = [System.IO.Path]::GetFullPath((Join-Path $StagingDir ($entryNorm.Replace('/', '\'))))
            if (-not $destPath.StartsWith($StagingFull, [System.StringComparison]::OrdinalIgnoreCase)) {
                throw "ZIP entry escapes staging directory: $($entry.FullName)"
            }
            if ($entryNorm.EndsWith('/')) {
                if (-not (Test-Path -LiteralPath $destPath -PathType Container)) {
                    New-Item -ItemType Directory -Path $destPath -Force | Out-Null
                }
            } else {
                $destParent = Split-Path -Parent $destPath
                if (-not [string]::IsNullOrWhiteSpace($destParent) -and -not (Test-Path -LiteralPath $destParent)) {
                    New-Item -ItemType Directory -Path $destParent -Force | Out-Null
                }
                $inStream = $null
                $outStream = $null
                try {
                    $inStream = $entry.Open()
                    $outStream = [System.IO.File]::Open($destPath, [System.IO.FileMode]::Create, [System.IO.FileAccess]::Write, [System.IO.FileShare]::None)
                    $inStream.CopyTo($outStream)
                } finally {
                    if ($null -ne $outStream) { $outStream.Dispose() }
                    if ($null -ne $inStream) { $inStream.Dispose() }
                }
            }
        }
    } finally {
        $archive.Dispose()
    }

    # 3. Verify BACKUP_MANIFEST.json integrity BEFORE touching target directory
    $ManifestPath = Join-Path $StagingDir 'BACKUP_MANIFEST.json'
    if (-not (Test-Path -LiteralPath $ManifestPath -PathType Leaf)) {
        throw "Archive is missing required BACKUP_MANIFEST.json! Refusing to restore."
    }

    $ManifestJson = [System.IO.File]::ReadAllText($ManifestPath, $Utf8NoBom)
    $Manifest = $ManifestJson | ConvertFrom-Json
    if ($null -eq $Manifest -or $null -eq $Manifest.files) {
        throw "BACKUP_MANIFEST.json is malformed or missing 'files' array."
    }

    $ManifestFiles = @($Manifest.files)
    Write-Host ("[MANIFEST] Product={0} Version={1} Created={2} Files={3}" -f $Manifest.product, $Manifest.version, $Manifest.createdAtUtc, $ManifestFiles.Length) -ForegroundColor Cyan

    $RestoreList = New-Object System.Collections.Generic.List[string]
    foreach ($entry in $ManifestFiles) {
        $relPath = [string]$entry.path
        $expectedSha = ([string]$entry.sha256).ToLowerInvariant()
        if (-not (Test-SafeRelativePath -RelativePath $relPath)) {
            throw "Manifest contains unsafe path: '$relPath'"
        }
        $stagedFile = [System.IO.Path]::GetFullPath((Join-Path $StagingDir ($relPath.Replace('/', '\'))))
        if (-not $stagedFile.StartsWith($StagingFull, [System.StringComparison]::OrdinalIgnoreCase)) {
            throw "Manifest entry escapes staging directory: '$relPath'"
        }
        if (-not (Test-Path -LiteralPath $stagedFile -PathType Leaf)) {
            throw "Manifest entry missing from archive: '$relPath'"
        }
        $actualSha = (Get-FileHash -LiteralPath $stagedFile -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actualSha -ne $expectedSha) {
            throw "Manifest SHA-256 mismatch for '$relPath'! Refusing to restore. Expected=$expectedSha Actual=$actualSha"
        }
        $RestoreList.Add($relPath)
    }

    Write-Host "[VERIFY] Manifest integrity verified OK ($($RestoreList.Count) file(s) matched SHA-256)." -ForegroundColor Green

    $NormalizedDataDir = $ResolvedDataDir.TrimEnd('\', '/')
    $UtcStamp = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')
    $PreRestoreDir = "$NormalizedDataDir.pre-restore-$UtcStamp"
    if (Test-Path -LiteralPath $PreRestoreDir) {
        $seq = 1
        while (Test-Path -LiteralPath ("$NormalizedDataDir.pre-restore-$UtcStamp-{0:D2}" -f $seq)) {
            $seq++
        }
        $PreRestoreDir = "$NormalizedDataDir.pre-restore-$UtcStamp-{0:D2}" -f $seq
    }

    $ExistingTargets = New-Object System.Collections.Generic.List[string]
    foreach ($item in @('crowdos-h2.mv.db', 'media', 'agent-memo.json', 'server-state.json')) {
        $candidate = Join-Path $NormalizedDataDir $item
        if (Test-Path -LiteralPath $candidate) {
            $ExistingTargets.Add($item)
        }
    }

    if ($DryRun) {
        Write-Host ""
        Write-Host "[DRY-RUN] Preview complete. No target files were modified." -ForegroundColor Yellow
        if ($ExistingTargets.Count -gt 0) {
            Write-Host "  Would move existing target items to safety folder: $PreRestoreDir"
            foreach ($item in $ExistingTargets) {
                Write-Host "    - $(Join-Path $NormalizedDataDir $item)"
            }
        } else {
            Write-Host "  Target directory has no existing runtime items to relocate."
        }
        Write-Host "  Would restore $($RestoreList.Count) verified file(s) into: $NormalizedDataDir"
        foreach ($rf in $RestoreList) {
            Write-Host "    + $rf"
        }
        if (Test-Path -LiteralPath (Join-Path $StagingDir 'postgres-dump.sql') -PathType Leaf) {
            Write-Host "  PostgreSQL dump detected (postgres-dump.sql):"
            Write-Host "    After live restore, import with: psql `$env:CROWDOS_DB_URL -f `"$NormalizedDataDir\postgres-dump.sql`""
        }
        return
    }

    # 4. Safely relocate existing runtime files before writing restored files
    if ($ExistingTargets.Count -gt 0) {
        Write-Host "[SAFETY] Moving existing target files to: $PreRestoreDir" -ForegroundColor Yellow
        New-Item -ItemType Directory -Path $PreRestoreDir -Force | Out-Null
        foreach ($item in $ExistingTargets) {
            Move-Item -LiteralPath (Join-Path $NormalizedDataDir $item) -Destination (Join-Path $PreRestoreDir $item) -Force
        }
    }

    # 5. Copy verified files cleanly into target directory
    if (-not (Test-Path -LiteralPath $NormalizedDataDir -PathType Container)) {
        New-Item -ItemType Directory -Path $NormalizedDataDir -Force | Out-Null
    }
    foreach ($rf in $RestoreList) {
        $src = Join-Path $StagingDir ($rf.Replace('/', '\'))
        $dst = Join-Path $NormalizedDataDir ($rf.Replace('/', '\'))
        $dstParent = Split-Path -Parent $dst
        if (-not [string]::IsNullOrWhiteSpace($dstParent) -and -not (Test-Path -LiteralPath $dstParent)) {
            New-Item -ItemType Directory -Path $dstParent -Force | Out-Null
        }
        Copy-Item -LiteralPath $src -Destination $dst -Force
    }

    # Preserve empty media/ directory if archive included one
    if ((Test-Path -LiteralPath (Join-Path $StagingDir 'media') -PathType Container) -and
        -not (Test-Path -LiteralPath (Join-Path $NormalizedDataDir 'media') -PathType Container)) {
        New-Item -ItemType Directory -Path (Join-Path $NormalizedDataDir 'media') -Force | Out-Null
    }

    Write-Host ""
    Write-Host "[DONE] CrowdOS restore completed successfully." -ForegroundColor Green
    Write-Host "  Restored Files : $($RestoreList.Count) verified file(s) -> $NormalizedDataDir"
    if ($ExistingTargets.Count -gt 0) {
        Write-Host "  Safety Backup  : $PreRestoreDir"
    }
    $restoredPgDump = Join-Path $NormalizedDataDir 'postgres-dump.sql'
    if (Test-Path -LiteralPath $restoredPgDump -PathType Leaf) {
        Write-Host "  PostgreSQL SQL : $restoredPgDump"
        Write-Host "                   Import into PostgreSQL with:"
        Write-Host "                   psql `$env:CROWDOS_DB_URL -f `"$restoredPgDump`""
    }
    Write-Host ""
    Write-Host "Next steps:"
    Write-Host "  1. Start crowdos-server (e.g. docker compose start crowdos-server)"
    Write-Host "  2. Verify health: Invoke-RestMethod http://127.0.0.1:8080/api/v1/system/health"
    if ($ExistingTargets.Count -gt 0) {
        Write-Host "  3. Once verified, you may delete the safety backup folder: $PreRestoreDir"
    }
} finally {
    if (Test-Path -LiteralPath $StagingDir) {
        Remove-Item -LiteralPath $StagingDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
