<#
.SYNOPSIS
    Builds and assembles a clean local release bundle for CrowdOS 1.8.3 on Windows.

.DESCRIPTION
    Windows PowerShell 5.1+ compatible local release packager for CrowdOS 1.8.3
    (JDK 17 LTS + Spring Boot 3.3.6 + Vue 3 / TypeScript / Vite).
    Builds the Vue 3 frontend (crowdos-web via npm ci + npm run build) into
    crowdos-server/src/main/resources/static/, builds crowdos-server and crowdos-cli
    safely (avoiding Windows file-lock failures on crowdos-cli when crowdos-mcp is
    running), packages crowdos-plugin/ into a cross-platform forward-slash ZIP archive,
    collects launch scripts and documentation, generates RELEASE_NOTES.txt, and
    computes + verifies deterministic SHA256SUMS.txt.

.PARAMETER Version
    Release version label embedded into RELEASE_NOTES.txt and summary output. Default: "1.8.3".

.PARAMETER OutputDir
    Target release directory (relative to repo root or absolute). Default: "dist/crowdos-1.8".

.PARAMETER SkipTests
    Pass -DskipTests to Maven during packaging.

.PARAMETER SkipFrontend
    Skip rebuilding crowdos-web (reuse existing crowdos-server/src/main/resources/static/).

.PARAMETER NoCleanCli
    Build crowdos-server cleanly (-pl crowdos-server -am) and reuse existing
    crowdos-cli/target/crowdos-cli-1.8.3.jar (or package crowdos-cli without clean) to
    avoid failing when an active crowdos-mcp process locks crowdos-cli on Windows.

.PARAMETER Offline
    Pass -o (offline mode) to Maven using the local ~/.m2/repository cache (and skip npm ci
    when crowdos-web/node_modules already exists).

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1 -NoCleanCli -SkipTests

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1 -Version 1.8.3 -OutputDir dist/crowdos-1.8 -NoCleanCli -Offline
#>
[CmdletBinding()]
param(
    [string]$Version = "1.8.3",
    [string]$OutputDir = "dist/crowdos-1.8",
    [switch]$SkipTests,
    [switch]$SkipFrontend,
    [switch]$NoCleanCli,
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'

$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$ServerJarName = 'crowdos-server-1.8.3.jar'
$CliJarName = 'crowdos-cli-1.8.3.jar'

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

function Test-FileLocked {
    param(
        [Parameter(Mandatory = $true)][string]$Path
    )
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        return $false
    }
    $stream = $null
    try {
        $stream = [System.IO.File]::Open(
            $Path,
            [System.IO.FileMode]::Open,
            [System.IO.FileAccess]::ReadWrite,
            [System.IO.FileShare]::None
        )
        return $false
    } catch [System.IO.IOException] {
        return $true
    } finally {
        if ($null -ne $stream) {
            $stream.Dispose()
        }
    }
}

function Resolve-NpmCommand {
    foreach ($name in @('npm.cmd', 'npm')) {
        $cmd = Get-Command $name -ErrorAction SilentlyContinue
        if ($null -ne $cmd) {
            return $cmd.Source
        }
    }
    throw "npm ('npm.cmd' / 'npm') was not found on PATH. Please install Node.js 20 LTS and retry."
}

function Invoke-Npm {
    param(
        [Parameter(Mandatory = $true)][string]$NpmBin,
        [Parameter(Mandatory = $true)][string]$WorkingDir,
        [Parameter(Mandatory = $true)][string[]]$Arguments
    )
    Write-Host "[WEB] Running: $NpmBin $($Arguments -join ' ')" -ForegroundColor Cyan
    Push-Location -LiteralPath $WorkingDir
    try {
        & $NpmBin @Arguments
        $exitCode = $LASTEXITCODE
        if ($exitCode -ne 0) {
            throw "npm command failed with exit code $exitCode (command: npm $($Arguments -join ' '))."
        }
    } finally {
        Pop-Location
    }
}

function Resolve-MavenCommand {
    $candidates = @('mvn.cmd', 'mvn')
    foreach ($name in $candidates) {
        $cmd = Get-Command $name -ErrorAction SilentlyContinue
        if ($null -ne $cmd) {
            return $cmd.Source
        }
    }
    foreach ($envVar in @($env:MAVEN_HOME, $env:M2_HOME)) {
        if (-not [string]::IsNullOrWhiteSpace($envVar)) {
            $trimmed = $envVar.TrimEnd('\', '/')
            $mvnCmd = Join-Path (Join-Path $trimmed 'bin') 'mvn.cmd'
            if (Test-Path -LiteralPath $mvnCmd -PathType Leaf) {
                return $mvnCmd
            }
        }
    }
    throw "Maven ('mvn' / 'mvn.cmd') was not found on PATH or MAVEN_HOME. Please install Maven 3.9+ (JDK 17+) and retry."
}

function Invoke-Maven {
    param(
        [Parameter(Mandatory = $true)][string]$MavenBin,
        [Parameter(Mandatory = $true)][string]$WorkingDir,
        [Parameter(Mandatory = $true)][string[]]$Arguments
    )
    Write-Host "[BUILD] Running: $MavenBin $($Arguments -join ' ')" -ForegroundColor Cyan
    Push-Location -LiteralPath $WorkingDir
    try {
        & $MavenBin @Arguments
        $exitCode = $LASTEXITCODE
        if ($exitCode -ne 0) {
            throw "Maven build failed with exit code $exitCode (command: mvn $($Arguments -join ' '))."
        }
    } finally {
        Pop-Location
    }
}

function Format-HumanSize {
    param(
        [Parameter(Mandatory = $true)][long]$Bytes
    )
    if ($Bytes -ge 1048576) {
        return ("{0:N2} MB" -f ($Bytes / 1048576.0))
    } elseif ($Bytes -ge 1024) {
        return ("{0:N1} KB" -f ($Bytes / 1024.0))
    } else {
        return ("{0} B" -f $Bytes)
    }
}

function New-CrossPlatformPluginZip {
    param(
        [Parameter(Mandatory = $true)][string]$SourceDir,
        [Parameter(Mandatory = $true)][string]$ZipPath,
        [Parameter(Mandatory = $true)][string]$RootPrefix
    )
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem

    if (Test-Path -LiteralPath $ZipPath) {
        Remove-Item -LiteralPath $ZipPath -Force
    }

    $normalizedRoot = $SourceDir.TrimEnd('\', '/')
    $allFiles = @(Get-ChildItem -LiteralPath $normalizedRoot -Recurse -File | Where-Object {
        $_.Name -ne '.DS_Store' -and $_.Name -ne 'Thumbs.db'
    })

    $entries = New-Object System.Collections.Generic.List[object]
    foreach ($file in $allFiles) {
        $rel = $file.FullName.Substring($normalizedRoot.Length).TrimStart('\', '/')
        $posixRel = $rel.Replace('\', '/')
        $entryName = "$RootPrefix/$posixRel"
        $entries.Add([PSCustomObject]@{
            FullName  = $file.FullName
            EntryName = $entryName
        })
    }

    # Ensure strict ordinal sort identical to LC_ALL=C sort
    $sortedEntries = $entries.ToArray()
    $entryKeys = New-Object string[] $sortedEntries.Length
    for ($i = 0; $i -lt $sortedEntries.Length; $i++) {
        $entryKeys[$i] = $sortedEntries[$i].EntryName
    }
    [System.Array]::Sort($entryKeys, $sortedEntries, [System.StringComparer]::Ordinal)

    $zipStream = $null
    $archive = $null
    try {
        $zipStream = [System.IO.File]::Open($ZipPath, [System.IO.FileMode]::Create, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
        $archive = New-Object System.IO.Compression.ZipArchive($zipStream, [System.IO.Compression.ZipArchiveMode]::Create, $false)

        foreach ($item in $sortedEntries) {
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
    } finally {
        if ($null -ne $archive) { $archive.Dispose() }
        if ($null -ne $zipStream) { $zipStream.Dispose() }
    }
}

function Get-GitShortCommit {
    param(
        [Parameter(Mandatory = $true)][string]$RepoRoot
    )
    $gitCmd = Get-Command git -ErrorAction SilentlyContinue
    if ($null -eq $gitCmd) {
        return 'unknown'
    }
    try {
        $sha = & $gitCmd.Source -C $RepoRoot rev-parse --short HEAD 2>$null
        if ($LASTEXITCODE -eq 0 -and -not [string]::IsNullOrWhiteSpace($sha)) {
            return $sha.Trim()
        }
    } catch {
    }
    return 'unknown'
}

# 1. Resolve repository root and target output directory safely
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = [System.IO.Path]::GetFullPath((Join-Path $ScriptDir '..'))

if (-not (Test-Path -LiteralPath (Join-Path $RepoRoot 'pom.xml') -PathType Leaf)) {
    throw "Could not locate CrowdOS repository root (missing pom.xml under $RepoRoot)."
}

if ([string]::IsNullOrWhiteSpace($Version)) {
    throw "Parameter -Version must not be empty."
}
if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    throw "Parameter -OutputDir must not be empty."
}

if ([System.IO.Path]::IsPathRooted($OutputDir)) {
    $ResolvedOutputDir = [System.IO.Path]::GetFullPath($OutputDir)
} else {
    $ResolvedOutputDir = [System.IO.Path]::GetFullPath((Join-Path $RepoRoot $OutputDir))
}

$NormalizedRepo = $RepoRoot.TrimEnd('\', '/')
$NormalizedOut = $ResolvedOutputDir.TrimEnd('\', '/')
$PathRoot = [System.IO.Path]::GetPathRoot($ResolvedOutputDir).TrimEnd('\', '/')
if ($NormalizedOut.Equals($NormalizedRepo, [System.StringComparison]::OrdinalIgnoreCase) -or
    $NormalizedOut.Equals($PathRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "Refusing to use unsafe -OutputDir '$ResolvedOutputDir'."
}

$ShortVersion = $Version
if ($Version -match '^(\d+\.\d+)') {
    $ShortVersion = $Matches[1]
}
$PluginZipName = "crowdos-plugin-$ShortVersion.zip"

$ServerJarSrc = Join-Path (Join-Path (Join-Path $RepoRoot 'crowdos-server') 'target') $ServerJarName
$CliJarSrc = Join-Path (Join-Path (Join-Path $RepoRoot 'crowdos-cli') 'target') $CliJarName
$PluginSrcDir = Join-Path $RepoRoot 'crowdos-plugin'
$WebSrcDir = Join-Path $RepoRoot 'crowdos-web'
$StaticIndexPath = Join-Path $RepoRoot 'crowdos-server\src\main\resources\static\index.html'

Write-Host "========================================================================" -ForegroundColor Green
Write-Host "  CrowdOS $Version Local Release Builder (Windows PowerShell, JDK 17+)" -ForegroundColor Green
Write-Host "  Repo Root : $RepoRoot"
Write-Host "  Output Dir: $ResolvedOutputDir"
Write-Host "  Flags     : SkipTests=$($SkipTests.IsPresent), SkipFrontend=$($SkipFrontend.IsPresent), NoCleanCli=$($NoCleanCli.IsPresent), Offline=$($Offline.IsPresent)"
Write-Host "========================================================================" -ForegroundColor Green

# 1b. Build Vue 3 + TypeScript frontend (crowdos-web) into crowdos-server/src/main/resources/static/
if ($SkipFrontend) {
    Write-Host "[WEB] -SkipFrontend set: reusing existing crowdos-server static assets." -ForegroundColor Yellow
} elseif (Test-Path -LiteralPath (Join-Path $WebSrcDir 'package.json') -PathType Leaf) {
    $NpmBin = Resolve-NpmCommand
    $NodeModulesDir = Join-Path $WebSrcDir 'node_modules'
    $LockFile = Join-Path $WebSrcDir 'package-lock.json'
    if ($Offline -and (Test-Path -LiteralPath $NodeModulesDir -PathType Container)) {
        Write-Host "[WEB] -Offline set and crowdos-web/node_modules exists: skipping npm ci." -ForegroundColor Yellow
    } elseif (Test-Path -LiteralPath $LockFile -PathType Leaf) {
        if ($Offline) {
            Invoke-Npm -NpmBin $NpmBin -WorkingDir $WebSrcDir -Arguments @('ci', '--offline')
        } else {
            Invoke-Npm -NpmBin $NpmBin -WorkingDir $WebSrcDir -Arguments @('ci')
        }
    } else {
        Invoke-Npm -NpmBin $NpmBin -WorkingDir $WebSrcDir -Arguments @('install')
    }
    Invoke-Npm -NpmBin $NpmBin -WorkingDir $WebSrcDir -Arguments @('run', 'build')
} else {
    throw "Missing crowdos-web/package.json at $WebSrcDir (use -SkipFrontend only when static assets are pre-built)."
}

if (-not (Test-Path -LiteralPath $StaticIndexPath -PathType Leaf)) {
    throw "Missing built Vue 3 static entry point: $StaticIndexPath"
}

# 2. Build Maven artifacts safely (JDK 17+)
$MavenBin = Resolve-MavenCommand
$CommonArgs = New-Object System.Collections.Generic.List[string]
$CommonArgs.Add('-B')
if ($Offline) {
    $CommonArgs.Add('-o')
}
if ($SkipTests) {
    $CommonArgs.Add('-DskipTests')
}

$CliJarLocked = Test-FileLocked -Path $CliJarSrc

if ($NoCleanCli) {
    $serverArgs = New-Object System.Collections.Generic.List[string]
    foreach ($a in $CommonArgs) { $serverArgs.Add($a) }
    $serverArgs.Add('clean')
    $serverArgs.Add('package')
    $serverArgs.Add('-pl')
    $serverArgs.Add('crowdos-server')
    $serverArgs.Add('-am')
    Invoke-Maven -MavenBin $MavenBin -WorkingDir $RepoRoot -Arguments $serverArgs.ToArray()

    if (Test-Path -LiteralPath $CliJarSrc -PathType Leaf) {
        Write-Host "[INFO] -NoCleanCli set: reusing existing $CliJarSrc (safe against active crowdos-mcp JAR lock)." -ForegroundColor Yellow
    } else {
        Write-Host "[INFO] -NoCleanCli set and $CliJarName not yet built: packaging crowdos-cli without 'clean'." -ForegroundColor Cyan
        $cliArgs = New-Object System.Collections.Generic.List[string]
        foreach ($a in $CommonArgs) { $cliArgs.Add($a) }
        $cliArgs.Add('package')
        $cliArgs.Add('-pl')
        $cliArgs.Add('crowdos-cli')
        $cliArgs.Add('-am')
        Invoke-Maven -MavenBin $MavenBin -WorkingDir $RepoRoot -Arguments $cliArgs.ToArray()
    }
} elseif ($CliJarLocked) {
    Write-Host "[WARN] Detected Windows file lock on $CliJarSrc (likely an active crowdos-mcp process)." -ForegroundColor Yellow
    Write-Host "[WARN] Building crowdos-server cleanly and safely reusing the existing locked $CliJarName." -ForegroundColor Yellow
    $serverArgs = New-Object System.Collections.Generic.List[string]
    foreach ($a in $CommonArgs) { $serverArgs.Add($a) }
    $serverArgs.Add('clean')
    $serverArgs.Add('package')
    $serverArgs.Add('-pl')
    $serverArgs.Add('crowdos-server')
    $serverArgs.Add('-am')
    Invoke-Maven -MavenBin $MavenBin -WorkingDir $RepoRoot -Arguments $serverArgs.ToArray()
} else {
    $reactorArgs = New-Object System.Collections.Generic.List[string]
    foreach ($a in $CommonArgs) { $reactorArgs.Add($a) }
    $reactorArgs.Add('package')
    Invoke-Maven -MavenBin $MavenBin -WorkingDir $RepoRoot -Arguments $reactorArgs.ToArray()
}

# Verify build outputs exist
if (-not (Test-Path -LiteralPath $ServerJarSrc -PathType Leaf)) {
    throw "Missing built server Fat JAR: $ServerJarSrc"
}
if (-not (Test-Path -LiteralPath $CliJarSrc -PathType Leaf)) {
    throw "Missing built CLI Fat JAR: $CliJarSrc"
}
if (-not (Test-Path -LiteralPath $PluginSrcDir -PathType Container)) {
    throw "Missing crowdos-plugin directory: $PluginSrcDir"
}

# 3. Prepare clean output directory
Write-Host "[STAGE] Preparing release directory: $ResolvedOutputDir" -ForegroundColor Cyan
if (Test-Path -LiteralPath $ResolvedOutputDir) {
    Remove-Item -LiteralPath $ResolvedOutputDir -Recurse -Force
}
New-Item -ItemType Directory -Path $ResolvedOutputDir -Force | Out-Null

$BinOutDir = Join-Path $ResolvedOutputDir 'bin'
$DocsOutDir = Join-Path $ResolvedOutputDir 'docs'
New-Item -ItemType Directory -Path $BinOutDir -Force | Out-Null
New-Item -ItemType Directory -Path $DocsOutDir -Force | Out-Null

# 4. Copy Fat JARs
Copy-Item -LiteralPath $ServerJarSrc -Destination (Join-Path $ResolvedOutputDir $ServerJarName) -Force
Copy-Item -LiteralPath $CliJarSrc -Destination (Join-Path $ResolvedOutputDir $CliJarName) -Force

# 5. Create cross-platform forward-slash crowdos-plugin-1.8.zip
$PluginZipPath = Join-Path $ResolvedOutputDir $PluginZipName
Write-Host "[STAGE] Creating cross-platform plugin archive: $PluginZipName" -ForegroundColor Cyan
New-CrossPlatformPluginZip -SourceDir $PluginSrcDir -ZipPath $PluginZipPath -RootPrefix 'crowdos-plugin'

# 6. Copy bin/ scripts
$BinFiles = @(
    @{ Src = (Join-Path (Join-Path (Join-Path $RepoRoot 'crowdos-server') 'bin') 'start-server.cmd');       Name = 'start-server.cmd' },
    @{ Src = (Join-Path (Join-Path (Join-Path $RepoRoot 'crowdos-server') 'bin') 'start-server.sh');        Name = 'start-server.sh' },
    @{ Src = (Join-Path (Join-Path (Join-Path $RepoRoot 'crowdos-server') 'bin') 'start-server-https.cmd'); Name = 'start-server-https.cmd' },
    @{ Src = (Join-Path (Join-Path (Join-Path $RepoRoot 'crowdos-server') 'bin') 'start-server-https.sh');  Name = 'start-server-https.sh' },
    @{ Src = (Join-Path (Join-Path (Join-Path $RepoRoot 'crowdos-cli') 'bin') 'crowdos.cmd');               Name = 'crowdos.cmd' },
    @{ Src = (Join-Path (Join-Path (Join-Path $RepoRoot 'crowdos-cli') 'bin') 'crowdos');                   Name = 'crowdos' }
)
foreach ($bf in $BinFiles) {
    if (-not (Test-Path -LiteralPath $bf.Src -PathType Leaf)) {
        throw "Missing required launch script: $($bf.Src)"
    }
    Copy-Item -LiteralPath $bf.Src -Destination (Join-Path $BinOutDir $bf.Name) -Force
}

# 7. Copy docs/
$DocFiles = @(
    'DATASETS_GUIDE.md',
    'FIELD_DEPLOY_GUIDE.md',
    'PLUGIN_GUIDE.md',
    'PRODUCTION_DEPLOY_GUIDE.md'
)
foreach ($docName in $DocFiles) {
    $srcDoc = Join-Path (Join-Path $RepoRoot 'docs') $docName
    if (-not (Test-Path -LiteralPath $srcDoc -PathType Leaf)) {
        throw "Missing required documentation file: $srcDoc"
    }
    Copy-Item -LiteralPath $srcDoc -Destination (Join-Path $DocsOutDir $docName) -Force
}

# 8. Copy root READMEs & LICENSE
foreach ($rootDoc in @('README.md', 'README_zh.md')) {
    $srcFile = Join-Path $RepoRoot $rootDoc
    if (-not (Test-Path -LiteralPath $srcFile -PathType Leaf)) {
        throw "Missing required root documentation file: $srcFile"
    }
    Copy-Item -LiteralPath $srcFile -Destination (Join-Path $ResolvedOutputDir $rootDoc) -Force
}
$LicenseSrc = Join-Path $RepoRoot 'LICENSE'
if (Test-Path -LiteralPath $LicenseSrc -PathType Leaf) {
    Copy-Item -LiteralPath $LicenseSrc -Destination (Join-Path $ResolvedOutputDir 'LICENSE') -Force
}

# 9. Generate RELEASE_NOTES.txt (UTF-8 no-BOM, LF)
$BuildUtc = [DateTime]::UtcNow.ToString('yyyy-MM-ddTHH:mm:ssZ')
$GitCommit = Get-GitShortCommit -RepoRoot $RepoRoot
$ReleaseNotesLines = @(
    "CrowdOS $Version Release Notes",
    "========================================================================",
    "Project      : CrowdOS - Ubiquitous Operating System for Crowdsourcing & MCS",
    "Organization : CrowdOS Group, Northwestern Polytechnical University (NWPU)",
    "Repository   : https://github.com/crowdosNWPU/CrowdOS",
    "License      : Apache License 2.0",
    "Build Time   : $BuildUtc",
    "Git Commit   : $GitCommit",
    "",
    "Bundle Contents",
    "------------------------------------------------------------------------",
    "- $ServerJarName      : All-in-one executable Spring Boot 3.3.6 live server + Vue 3 UI (JDK 17+)",
    "- $CliJarName         : Executable CLI, interactive agent, and 11-tool Stdio MCP server (JDK 17+)",
    "- $PluginZipName      : Antigravity / Claude Code / Cursor MCP plugin bundle",
    "- bin/                : Cross-platform HTTP, local HTTPS (keytool), and CLI scripts",
    "- docs/               : DATASETS_GUIDE.md, FIELD_DEPLOY_GUIDE.md, PLUGIN_GUIDE.md, PRODUCTION_DEPLOY_GUIDE.md",
    "- README.md / README_zh.md / LICENSE / SHA256SUMS.txt",
    "",
    "CrowdOS 1.8.3 Highlights (Governance RBAC, Auto-Sandbox, Worker Wallet & Payout SPI)",
    "------------------------------------------------------------------------",
    "- Governance, Bilateral RBAC & Auto-Sandbox (v1.8.3, Schema v9): 4-role RBAC",
    "  (ADMIN/REVIEWER/MEMBER/WORKER) with TaskOwnershipGuard (403 FORBIDDEN_NOT_OWNER),",
    "  anti-self-claim (400 SELF_CLAIM_FORBIDDEN), submission-protected soft-delete",
    "  Recycle Bin (409 TASK_HAS_SUBMISSIONS + restore/purge), global AuditLog +",
    "  UTF-8 BOM CSV export, and visitor Auto-Sandbox isolation with TTL cleanup.",
    "- Worker Wallet & Pluggable Payout Gateway SPI (v1.8.3, Schema v9): AES-256-GCM",
    "  encrypted payout profiles + QR upload, mobile /worker wallet & withdrawals,",
    "  3 CSV disbursement templates (STANDARD/CAMPUS_HR/ALIPAY_BATCH), receipt upload,",
    "  and PayoutGatewayProvider SPI (MANUAL_OFFLINE/MOCK_SANDBOX/ALIPAY_SANDBOX) with",
    "  4-layer PayoutRiskGuard (RBAC lock, single/daily limits, dual approval, idempotency).",
    "- Frontend UI/UX Overhaul (v1.8.2): Spacious airy Light-first + matched Dark",
    "  design system (unified Naive UI + Tailwind tokens, lucide-vue-next vector",
    "  icons with zero emoji clutter, spring motion transitions & gliding pill",
    "  controls); Fulcrum-style collapsible sidebar + Map-First dispatch with",
    "  advanced tools menu & docked CrowdBot; Scale AI-style full-width 3-panel",
    "  Review & inline 2D BBox Annotation Studio; Premise-style standalone mobile",
    "  /worker App shell; and W&B + Kepler.gl crisp Research Lab.",
    "- Field-to-Dataset & QA Workbench (v1.8.0, Schema v8): Zero-dependency HTML5",
    "  Canvas 2D bounding-box annotator (normalized [0,1] coords + class palette),",
    "  two-stage QA verification (requireSecondReview -> PENDING_SECOND_REVIEW ->",
    "  APPROVED), worker rejection appeal & resolution workflow (UPHOLD/DENY +",
    "  credibility restore), auditable frozen Payout Batches (crowdos_payout_batches,",
    "  LOCKED -> PAID, zero double-payout, UTF-8 BOM financial CSV), 5-format AI",
    "  training-ready dataset exports (STANDARD / YOLO / COCO / HUGGINGFACE /",
    "  GEOPACKAGE), Python & TypeScript SDK full parity, and tightened Dependabot.",
    "- AI Multimodal, 15-Algo OS & E2E Reliability (M11-M14): CrowdOS-VLM v2",
    "  multimodal UI guide + strict-JSON remote VLM pre-review, 12-tool CrowdBot",
    "  plain-language NL task dispatch & live worker pre-check, 15 built-in & Java",
    "  SPI algorithms (8 verified @PaperReference papers incl. CCS_TA [UbiComp 2015]",
    "  & iCrowd [IEEE TMC 2016]) + 1-click paper reproduction & statistical",
    "  significance pack (paired t-test / Wilcoxon / Cohen's d), plus 21-item real",
    "  Chrome CDP E2E regression suite & 500-worker / 200-task load benchmark.",
    "- Backend Architecture Slimming & Production Ops (v1.7.0): LiveCrowdServiceImpl",
    "  decomposed across 10 domain delegates (service.domain.*) and H2RuntimeDatabase",
    "  across 7 JDBC repositories (persistence.*); Spring Boot Actuator + Micrometer",
    "  Prometheus (/actuator/prometheus) + 11-panel Grafana dashboard (--profile",
    "  monitoring); HikariCP PostgreSQL pooling & DDL-only H2 WRITE_DELAY=0; token-",
    "  bucket API rate limiting & HTTP security headers; cross-platform backup/restore",
    "  scripts; 2C4G Cloud VPS guide (docs/PRODUCTION_DEPLOY_GUIDE.md); CodeQL & CI.",
    "- Open Multi-Tenant Ecosystem & Paper OS Core (v1.5.0-v1.6.0): Multi-workspace",
    "  isolation (X-CrowdOS-Workspace), scoped crdos_live_* App API Keys, official",
    "  zero-dep Python & TypeScript SDKs, pure-JDK AWS SigV4 S3/MinIO media storage,",
    "  conditional visibleWhen forms, Gold Standard auto-grading + WorkerTier gating,",
    "  TRAF polygon/polyline auto-decomposition & periodic patrol schedules, IRM",
    "  cross-task data reuse & TSP route bundling, Kernel InterruptManager SLA",
    "  watchdog, multimodal sensing & TRO IDW spatial heatmap.",
    "- Modernized Stack & MCP Bridge: Eclipse Temurin JDK 17 LTS, Spring Boot 3.3.6,",
    "  embedded H2 2.2.224 / PostgreSQL 16, Vue 3 + TypeScript + Vite + Naive UI +",
    "  Tailwind CSS + Leaflet SPA compiled into a single zero-Node Fat JAR, plus",
    "  GeoLife/Foursquare/Taxi adapters, offline PWA worker, webhooks & 11-tool MCP.",
    "",
    "Quick Start",
    "------------------------------------------------------------------------",
    "  HTTP Live Server  : bin\start-server.cmd   (or ./bin/start-server.sh)",
    "  HTTPS Field Mode  : bin\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026",
    "  CLI & MCP Server  : bin\crowdos.cmd algo list --papers --format md",
    "                      bin\crowdos.cmd live status",
    "                      java -jar $CliJarName mcp",
    "  Verify Checksums  : sha256sum -c SHA256SUMS.txt",
    ""
)
$ReleaseNotesPath = Join-Path $ResolvedOutputDir 'RELEASE_NOTES.txt'
Write-Utf8NoBomFile -Path $ReleaseNotesPath -Content ($ReleaseNotesLines -join "`n")

# 10. Generate deterministic SHA256SUMS.txt (sorted ordinal, lowercase hex + two spaces + POSIX relative path)
$ChecksumsPath = Join-Path $ResolvedOutputDir 'SHA256SUMS.txt'
$ReleaseFiles = @(Get-ChildItem -LiteralPath $ResolvedOutputDir -Recurse -File | Where-Object {
    $_.FullName -ne $ChecksumsPath
})

$FileRecords = New-Object System.Collections.Generic.List[object]
foreach ($rf in $ReleaseFiles) {
    $rel = $rf.FullName.Substring($NormalizedOut.Length).TrimStart('\', '/')
    $posixRel = $rel.Replace('\', '/')
    $hash = (Get-FileHash -LiteralPath $rf.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $FileRecords.Add([PSCustomObject]@{
        RelativePath = $posixRel
        FullName     = $rf.FullName
        Length       = $rf.Length
        Sha256       = $hash
    })
}

$SortedRecords = $FileRecords.ToArray()
$SortKeys = New-Object string[] $SortedRecords.Length
for ($i = 0; $i -lt $SortedRecords.Length; $i++) {
    $SortKeys[$i] = $SortedRecords[$i].RelativePath
}
[System.Array]::Sort($SortKeys, $SortedRecords, [System.StringComparer]::Ordinal)

$ChecksumLines = New-Object System.Collections.Generic.List[string]
foreach ($rec in $SortedRecords) {
    $ChecksumLines.Add("$($rec.Sha256)  $($rec.RelativePath)")
}
Write-Utf8NoBomFile -Path $ChecksumsPath -Content (($ChecksumLines -join "`n") + "`n")

# 11. Self-verify SHA256SUMS.txt
$VerifiedCount = 0
$MismatchCount = 0
$ParsedLines = @([System.IO.File]::ReadAllLines($ChecksumsPath, $Utf8NoBom) | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
foreach ($line in $ParsedLines) {
    if ($line -match '^([0-9a-f]{64})  (.+)$') {
        $expectedHash = $Matches[1]
        $relPosix = $Matches[2]
        $targetPath = Join-Path $ResolvedOutputDir ($relPosix.Replace('/', '\'))
        if (-not (Test-Path -LiteralPath $targetPath -PathType Leaf)) {
            $MismatchCount++
            continue
        }
        $actualHash = (Get-FileHash -LiteralPath $targetPath -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actualHash -eq $expectedHash) {
            $VerifiedCount++
        } else {
            $MismatchCount++
        }
    } else {
        $MismatchCount++
    }
}

if ($MismatchCount -gt 0 -or $VerifiedCount -ne $SortedRecords.Length) {
    throw "SHA256SUMS.txt verification failed (verified=$VerifiedCount, expected=$($SortedRecords.Length), mismatches=$MismatchCount)."
}

# 12. Print crisp release summary table
[long]$TotalBytes = 0
Write-Host ""
Write-Host "Release Bundle Summary ($ResolvedOutputDir)" -ForegroundColor Green
Write-Host ("{0,-38} {1,12}  {2}" -f "Artifact", "Size", "SHA-256 (prefix)")
Write-Host ("{0,-38} {1,12}  {2}" -f ("-" * 38), ("-" * 12), ("-" * 20))
foreach ($rec in $SortedRecords) {
    $TotalBytes += $rec.Length
    Write-Host ("{0,-38} {1,12}  {2}..." -f $rec.RelativePath, (Format-HumanSize -Bytes $rec.Length), $rec.Sha256.Substring(0, 16))
}
$ChecksumFileInfo = Get-Item -LiteralPath $ChecksumsPath
$TotalBytes += $ChecksumFileInfo.Length
Write-Host ("{0,-38} {1,12}  {2}" -f "SHA256SUMS.txt", (Format-HumanSize -Bytes $ChecksumFileInfo.Length), "(manifest)")
Write-Host ("{0,-38} {1,12}  {2}" -f ("-" * 38), ("-" * 12), ("-" * 20))
Write-Host ("Total: {0} files ({1}) | SHA-256 Verification: OK ({2}/{3} verified)" -f ($SortedRecords.Length + 1), (Format-HumanSize -Bytes $TotalBytes), $VerifiedCount, $SortedRecords.Length) -ForegroundColor Green
