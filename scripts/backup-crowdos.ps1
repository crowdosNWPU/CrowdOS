<#
.SYNOPSIS
    CrowdOS v1.7.0 Automated Backup Utility for Windows PowerShell 5.1+.

.DESCRIPTION
    Safely snapshots CrowdOS runtime data (crowdos-h2.mv.db, media/, agent-memo.json,
    server-state.json) and an optional PostgreSQL pg_dump into a staging directory,
    generates BACKUP_MANIFEST.json with deterministic SHA-256 checksums, creates a
    cross-platform forward-slash ZIP archive (crowdos-backup-<UTC-timestamp>.zip) with
    a companion .sha256 file, and automatically prunes older backups beyond -Retain.

.PARAMETER DataDir
    CrowdOS runtime data directory. Default: "./crowdos-runtime-data".

.PARAMETER OutputDir
    Target directory for backup archives and .sha256 files. Default: "./backups".

.PARAMETER Retain
    Number of most recent backup archives to retain (older archives are pruned). Default: 7.

.PARAMETER PgUrl
    Optional PostgreSQL connection URL (postgresql://... or jdbc:postgresql://...).
    When set, invokes pg_dump into postgres-dump.sql inside the backup bundle.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\backup-crowdos.ps1

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\backup-crowdos.ps1 -DataDir .\crowdos-runtime-data -OutputDir .\backups -Retain 14
#>
[CmdletBinding()]
param(
    [string]$DataDir = "./crowdos-runtime-data",
    [string]$OutputDir = "./backups",
    [int]$Retain = 7,
    [string]$PgUrl = ""
)

$ErrorActionPreference = 'Stop'

$CrowdOSVersion = '1.7.0'
$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)

if ($Retain -lt 1) {
    throw "Parameter -Retain must be an integer >= 1 (got: $Retain)."
}
if ([string]::IsNullOrWhiteSpace($DataDir)) {
    throw "Parameter -DataDir must not be empty."
}
if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    throw "Parameter -OutputDir must not be empty."
}

function Write-Utf8NoBomFile {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$Content
    )
    $parent = Split-Path -Parent $Path
    if (-not [string]::IsNullOrWhiteSpace($parent) -and -not (Test-Path -LiteralPath $parent)) {
        New-Item -ItemType Directory -Path $parent -Force | Out-Null
    }
    [System.IO.File]::WriteAllText($Path, $Content, $Utf8NoBom)
}

function Format-HumanSize {
    param([Parameter(Mandatory = $true)][long]$Bytes)
    if ($Bytes -ge 1048576) {
        return ("{0:N2} MB" -f ($Bytes / 1048576.0))
    } elseif ($Bytes -ge 1024) {
        return ("{0:N1} KB" -f ($Bytes / 1024.0))
    } else {
        return ("{0} B" -f $Bytes)
    }
}

function ConvertTo-JsonString {
    param([AllowEmptyString()][string]$Value)
    if ($null -eq $Value) { return '""' }
    $sb = New-Object System.Text.StringBuilder
    [void]$sb.Append('"')
    foreach ($ch in $Value.ToCharArray()) {
        switch ([int]$ch) {
            34 { [void]$sb.Append('\"') }   # "
            92 { [void]$sb.Append('\\') }   # \
            8  { [void]$sb.Append('\b') }
            12 { [void]$sb.Append('\f') }
            10 { [void]$sb.Append('\n') }
            13 { [void]$sb.Append('\r') }
            9  { [void]$sb.Append('\t') }
            default {
                if ([int]$ch -lt 32) {
                    [void]$sb.Append(('\u{0:x4}' -f [int]$ch))
                } else {
                    [void]$sb.Append($ch)
                }
            }
        }
    }
    [void]$sb.Append('"')
    return $sb.ToString()
}

function Protect-PgUrlDisplay {
    param([string]$Url)
    return ($Url -replace '(://[^:/@]+):[^@]*@', '$1:***@')
}

function New-CrossPlatformBackupZip {
    param(
        [Parameter(Mandatory = $true)][string]$StagingDir,
        [Parameter(Mandatory = $true)][string]$ZipPath
    )
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem

    if (Test-Path -LiteralPath $ZipPath) {
        Remove-Item -LiteralPath $ZipPath -Force
    }

    $normalizedRoot = $StagingDir.TrimEnd('\', '/')
    $allFiles = @(Get-ChildItem -LiteralPath $normalizedRoot -Recurse -File)
    $allDirs = @(Get-ChildItem -LiteralPath $normalizedRoot -Recurse -Directory)

    $entries = New-Object System.Collections.Generic.List[object]
    foreach ($file in $allFiles) {
        $rel = $file.FullName.Substring($normalizedRoot.Length).TrimStart('\', '/').Replace('\', '/')
        $entries.Add([PSCustomObject]@{
            IsDir     = $false
            FullName  = $file.FullName
            EntryName = $rel
        })
    }
    # Preserve empty directories (e.g., an empty media/ folder)
    foreach ($dir in $allDirs) {
        $hasChildren = @(Get-ChildItem -LiteralPath $dir.FullName -Force).Length -gt 0
        if (-not $hasChildren) {
            $rel = $dir.FullName.Substring($normalizedRoot.Length).TrimStart('\', '/').Replace('\', '/') + '/'
            $entries.Add([PSCustomObject]@{
                IsDir     = $true
                FullName  = $dir.FullName
                EntryName = $rel
            })
        }
    }

    $sortedEntries = $entries.ToArray()
    $keys = New-Object string[] $sortedEntries.Length
    for ($i = 0; $i -lt $sortedEntries.Length; $i++) {
        $keys[$i] = $sortedEntries[$i].EntryName
    }
    [System.Array]::Sort($keys, $sortedEntries, [System.StringComparer]::Ordinal)

    $zipStream = $null
    $archive = $null
    try {
        $zipStream = [System.IO.File]::Open($ZipPath, [System.IO.FileMode]::Create, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
        $archive = New-Object System.IO.Compression.ZipArchive($zipStream, [System.IO.Compression.ZipArchiveMode]::Create, $false)

        foreach ($item in $sortedEntries) {
            if ($item.IsDir) {
                [void]$archive.CreateEntry($item.EntryName)
            } else {
                $zipEntry = $archive.CreateEntry($item.EntryName, [System.IO.Compression.CompressionLevel]::Optimal)
                $fileStream = $null
                $entryStream = $null
                try {
                    $fileStream = [System.IO.File]::OpenRead($item.FullName)
                    $entryStream = $zipEntry.Open()
                    $fileStream.CopyTo($entryStream)
                } finally {
                    if ($null -ne $entryStream) { $entryStream.Dispose() }
                    if ($null -ne $fileStream) { $fileStream.Dispose() }
                }
            }
        }
    } finally {
        if ($null -ne $archive) { $archive.Dispose() }
        if ($null -ne $zipStream) { $zipStream.Dispose() }
    }
}

if ([System.IO.Path]::IsPathRooted($DataDir)) {
    $ResolvedDataDir = [System.IO.Path]::GetFullPath($DataDir)
} else {
    $ResolvedDataDir = [System.IO.Path]::GetFullPath((Join-Path (Get-Location).Path $DataDir))
}
if ([System.IO.Path]::IsPathRooted($OutputDir)) {
    $ResolvedOutputDir = [System.IO.Path]::GetFullPath($OutputDir)
} else {
    $ResolvedOutputDir = [System.IO.Path]::GetFullPath((Join-Path (Get-Location).Path $OutputDir))
}

if (-not (Test-Path -LiteralPath $ResolvedDataDir -PathType Container) -and [string]::IsNullOrWhiteSpace($PgUrl)) {
    throw "Data directory does not exist: $ResolvedDataDir"
}

if (-not (Test-Path -LiteralPath $ResolvedOutputDir -PathType Container)) {
    New-Item -ItemType Directory -Path $ResolvedOutputDir -Force | Out-Null
}

$NowUtc = [DateTime]::UtcNow
$UtcStamp = $NowUtc.ToString('yyyyMMddTHHmmssZ')
$CreatedUtc = $NowUtc.ToString('yyyy-MM-ddTHH:mm:ssZ')

$ArchiveBaseName = "crowdos-backup-$UtcStamp.zip"
$ArchivePath = Join-Path $ResolvedOutputDir $ArchiveBaseName
if (Test-Path -LiteralPath $ArchivePath) {
    $seq = 1
    while (Test-Path -LiteralPath (Join-Path $ResolvedOutputDir ("crowdos-backup-$UtcStamp-{0:D2}.zip" -f $seq))) {
        $seq++
    }
    $ArchiveBaseName = "crowdos-backup-$UtcStamp-{0:D2}.zip" -f $seq
    $ArchivePath = Join-Path $ResolvedOutputDir $ArchiveBaseName
}
$Sha256Path = "$ArchivePath.sha256"

Write-Host "========================================================================" -ForegroundColor Green
Write-Host "  CrowdOS $CrowdOSVersion Backup Utility (Windows PowerShell)" -ForegroundColor Green
Write-Host "  Data Dir  : $ResolvedDataDir"
Write-Host "  Output Dir: $ResolvedOutputDir"
Write-Host "  Retain    : $Retain backup(s)"
if (-not [string]::IsNullOrWhiteSpace($PgUrl)) {
    Write-Host "  PostgreSQL: $(Protect-PgUrlDisplay -Url $PgUrl)"
}
Write-Host "========================================================================" -ForegroundColor Green

$StagingDir = Join-Path ([System.IO.Path]::GetTempPath()) ("crowdos-backup-stage-" + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $StagingDir -Force | Out-Null

try {
    $FoundAny = $false
    if (Test-Path -LiteralPath $ResolvedDataDir -PathType Container) {
        $h2Src = Join-Path $ResolvedDataDir 'crowdos-h2.mv.db'
        if (Test-Path -LiteralPath $h2Src -PathType Leaf) {
            Write-Host "[STAGE] Copying crowdos-h2.mv.db" -ForegroundColor Cyan
            Write-Host "[NOTE]  For active high-write H2 deployments, stopping crowdos-server before backup guarantees snapshot consistency." -ForegroundColor Yellow
            Copy-Item -LiteralPath $h2Src -Destination (Join-Path $StagingDir 'crowdos-h2.mv.db') -Force
            $FoundAny = $true
        }

        $mediaSrc = Join-Path $ResolvedDataDir 'media'
        if (Test-Path -LiteralPath $mediaSrc -PathType Container) {
            Write-Host "[STAGE] Copying media/ directory" -ForegroundColor Cyan
            Copy-Item -LiteralPath $mediaSrc -Destination (Join-Path $StagingDir 'media') -Recurse -Force
            $FoundAny = $true
        }

        $memoSrc = Join-Path $ResolvedDataDir 'agent-memo.json'
        if (Test-Path -LiteralPath $memoSrc -PathType Leaf) {
            Write-Host "[STAGE] Copying agent-memo.json" -ForegroundColor Cyan
            Copy-Item -LiteralPath $memoSrc -Destination (Join-Path $StagingDir 'agent-memo.json') -Force
            $FoundAny = $true
        }

        $stateSrc = Join-Path $ResolvedDataDir 'server-state.json'
        if (Test-Path -LiteralPath $stateSrc -PathType Leaf) {
            Write-Host "[STAGE] Copying server-state.json" -ForegroundColor Cyan
            Copy-Item -LiteralPath $stateSrc -Destination (Join-Path $StagingDir 'server-state.json') -Force
            $FoundAny = $true
        }
    }

    $PostgresIncluded = $false
    if (-not [string]::IsNullOrWhiteSpace($PgUrl)) {
        $pgDumpCmd = Get-Command pg_dump -ErrorAction SilentlyContinue
        if ($null -eq $pgDumpCmd) {
            throw "-PgUrl specified but 'pg_dump' was not found in PATH. Install PostgreSQL client tools and retry."
        }
        $normalizedPgUrl = $PgUrl -replace '^jdbc:', ''
        $pgDumpOut = Join-Path $StagingDir 'postgres-dump.sql'
        Write-Host "[STAGE] Dumping PostgreSQL database via pg_dump -> postgres-dump.sql" -ForegroundColor Cyan
        & $pgDumpCmd.Source '--format=plain' '--no-owner' '--no-acl' "--file=$pgDumpOut" $normalizedPgUrl
        if ($LASTEXITCODE -ne 0) {
            throw "pg_dump failed with exit code $LASTEXITCODE."
        }
        $PostgresIncluded = $true
        $FoundAny = $true
    }

    if (-not $FoundAny) {
        throw "No CrowdOS runtime artifacts found in '$ResolvedDataDir' (checked crowdos-h2.mv.db, media/, agent-memo.json, server-state.json) and no -PgUrl provided."
    }

    # Hash every staged file in deterministic ordinal order
    $normalizedStaging = $StagingDir.TrimEnd('\', '/')
    $stagedFiles = @(Get-ChildItem -LiteralPath $normalizedStaging -Recurse -File)

    $records = New-Object System.Collections.Generic.List[object]
    [long]$TotalBytes = 0
    foreach ($sf in $stagedFiles) {
        $rel = $sf.FullName.Substring($normalizedStaging.Length).TrimStart('\', '/').Replace('\', '/')
        $hash = (Get-FileHash -LiteralPath $sf.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        $TotalBytes += $sf.Length
        $records.Add([PSCustomObject]@{
            Path      = $rel
            SizeBytes = [long]$sf.Length
            Sha256    = $hash
        })
    }

    $sortedRecords = $records.ToArray()
    $sortKeys = New-Object string[] $sortedRecords.Length
    for ($i = 0; $i -lt $sortedRecords.Length; $i++) {
        $sortKeys[$i] = $sortedRecords[$i].Path
    }
    [System.Array]::Sort($sortKeys, $sortedRecords, [System.StringComparer]::Ordinal)

    # Build deterministic UTF-8 no-BOM BACKUP_MANIFEST.json (always JSON array for files)
    $manifestLines = New-Object System.Collections.Generic.List[string]
    $manifestLines.Add('{')
    $manifestLines.Add('  "schemaVersion": 1,')
    $manifestLines.Add('  "product": "CrowdOS",')
    $manifestLines.Add("  `"version`": $(ConvertTo-JsonString $CrowdOSVersion),")
    $manifestLines.Add("  `"createdAtUtc`": $(ConvertTo-JsonString $CreatedUtc),")
    $manifestLines.Add("  `"archiveName`": $(ConvertTo-JsonString $ArchiveBaseName),")
    $manifestLines.Add('  "format": "zip",')
    $manifestLines.Add("  `"sourceDataDir`": $(ConvertTo-JsonString ($ResolvedDataDir.Replace('\', '/'))),")
    $manifestLines.Add("  `"postgresIncluded`": $($PostgresIncluded.ToString().ToLowerInvariant()),")
    $manifestLines.Add("  `"fileCount`": $($sortedRecords.Length),")
    $manifestLines.Add("  `"totalBytes`": $TotalBytes,")
    $manifestLines.Add('  "files": [')
    for ($i = 0; $i -lt $sortedRecords.Length; $i++) {
        $rec = $sortedRecords[$i]
        $comma = if ($i -lt ($sortedRecords.Length - 1)) { ',' } else { '' }
        $manifestLines.Add("    {`"path`": $(ConvertTo-JsonString $rec.Path), `"sizeBytes`": $($rec.SizeBytes), `"sha256`": `"$($rec.Sha256)`"}$comma")
    }
    $manifestLines.Add('  ]')
    $manifestLines.Add('}')
    Write-Utf8NoBomFile -Path (Join-Path $StagingDir 'BACKUP_MANIFEST.json') -Content (($manifestLines -join "`n") + "`n")

    Write-Host "[ARCHIVE] Creating $ArchivePath" -ForegroundColor Cyan
    New-CrossPlatformBackupZip -StagingDir $StagingDir -ZipPath $ArchivePath

    $ArchiveHash = (Get-FileHash -LiteralPath $ArchivePath -Algorithm SHA256).Hash.ToLowerInvariant()
    $ArchiveBytes = (Get-Item -LiteralPath $ArchivePath).Length
    Write-Utf8NoBomFile -Path $Sha256Path -Content "$ArchiveHash  $ArchiveBaseName`n"

    # Prune backups beyond -Retain count (newest first by UTC filename)
    $PrunedCount = 0
    $existingArchives = @(Get-ChildItem -LiteralPath $ResolvedOutputDir -Filter 'crowdos-backup-*.zip' -File | Sort-Object -Property Name -Descending)
    if ($existingArchives.Length -gt $Retain) {
        for ($idx = $Retain; $idx -lt $existingArchives.Length; $idx++) {
            $oldArchive = $existingArchives[$idx]
            Write-Host "[PRUNE] Removing old backup: $($oldArchive.Name)" -ForegroundColor Yellow
            Remove-Item -LiteralPath $oldArchive.FullName -Force
            $oldSha = "$($oldArchive.FullName).sha256"
            if (Test-Path -LiteralPath $oldSha -PathType Leaf) {
                Remove-Item -LiteralPath $oldSha -Force
            }
            $PrunedCount++
        }
    }

    Write-Host ""
    Write-Host "[DONE] CrowdOS backup completed successfully." -ForegroundColor Green
    Write-Host "  Archive  : $ArchivePath ($(Format-HumanSize -Bytes $ArchiveBytes))"
    Write-Host "  Checksum : $Sha256Path ($($ArchiveHash.Substring(0, 16))...)"
    Write-Host "  Files    : $($sortedRecords.Length) file(s) ($(Format-HumanSize -Bytes $TotalBytes) raw) + BACKUP_MANIFEST.json"
    Write-Host "  Retention: kept up to $Retain backup(s), pruned $PrunedCount old archive(s)"
} finally {
    if (Test-Path -LiteralPath $StagingDir) {
        Remove-Item -LiteralPath $StagingDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
