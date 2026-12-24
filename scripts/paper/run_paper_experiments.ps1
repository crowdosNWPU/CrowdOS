<#
.SYNOPSIS
    One-click CrowdOS paper experiment reproducibility runner for Windows (PowerShell 5.1+).

.DESCRIPTION
    Compiles SimulationSystem and its upstream CrowdOS modules (kernel, DataService, ALGO),
    assembles the runtime classpath cleanly without stale ~/.m2 reactor collisions, and
    invokes cn.crowdos.simsys.experiment.PaperReproRunner to generate publication-ready
    IEEE booktabs LaTeX tables, Okabe-Ito colorblind-safe SVG figures, verified runtime
    @PaperReference BibTeX, paired statistical significance reports (Student's t-test,
    Wilcoxon signed-rank test, Cohen's d, 95% CI), SUMMARY.md, and MANIFEST_SHA256.txt.

.PARAMETER OutDir
    Output directory for all generated publication artifacts. Default: ".\paper-repro-out".

.PARAMETER Seed
    Base random seed for multi-seed reproducibility. Default: 42.

.PARAMETER Seeds
    Number of consecutive seeds to run per scenario (Seed .. Seed+Seeds-1). Default: 5.

.PARAMETER Scenarios
    Comma-separated list of synthetic presets and/or built-in real dataset samples.
    Default: "CAMPUS_MCS,CLUSTERED_HOTSPOTS,ROBUST_STRESS,HETERO_COLLAB,geolife_sample,foursquare_sample".

.PARAMETER SkipBuild
    Skip Maven compilation and reuse already-compiled reactor classes / cached classpath.

.PARAMETER Offline
    Pass -o (offline mode) to Maven using the local ~/.m2/repository cache.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\paper\run_paper_experiments.ps1

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\paper\run_paper_experiments.ps1 -OutDir .\repro-smoke -Seed 42 -Seeds 2 -Scenarios "CAMPUS_MCS,geolife_sample" -SkipBuild
#>
[CmdletBinding()]
param(
    [string]$OutDir = ".\paper-repro-out",
    [long]$Seed = 42,
    [int]$Seeds = 5,
    [string]$Scenarios = "CAMPUS_MCS,CLUSTERED_HOTSPOTS,ROBUST_STRESS,HETERO_COLLAB,geolife_sample,foursquare_sample",
    [switch]$SkipBuild,
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'

function Resolve-JavaCommand {
    if (-not [string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
        $trimmed = $env:JAVA_HOME.TrimEnd('\', '/')
        $javaExe = Join-Path (Join-Path $trimmed 'bin') 'java.exe'
        if (Test-Path -LiteralPath $javaExe -PathType Leaf) {
            return $javaExe
        }
        $javaBin = Join-Path (Join-Path $trimmed 'bin') 'java'
        if (Test-Path -LiteralPath $javaBin -PathType Leaf) {
            return $javaBin
        }
    }
    $cmd = Get-Command 'java' -ErrorAction SilentlyContinue
    if ($null -ne $cmd) {
        return $cmd.Source
    }
    throw "Java 17+ ('java') was not found on PATH or JAVA_HOME. Please install JDK 17+ and retry."
}

function Resolve-MavenCommand {
    foreach ($envVar in @($env:MAVEN_HOME, $env:M2_HOME)) {
        if (-not [string]::IsNullOrWhiteSpace($envVar)) {
            $trimmed = $envVar.TrimEnd('\', '/')
            foreach ($binName in @('mvn.cmd', 'mvn')) {
                $candidate = Join-Path (Join-Path $trimmed 'bin') $binName
                if (Test-Path -LiteralPath $candidate -PathType Leaf) {
                    return $candidate
                }
            }
        }
    }
    foreach ($name in @('mvn.cmd', 'mvn')) {
        $cmd = Get-Command $name -ErrorAction SilentlyContinue
        if ($null -ne $cmd) {
            return $cmd.Source
        }
    }
    throw "Maven ('mvn' / 'mvn.cmd') was not found on PATH, MAVEN_HOME, or M2_HOME. Please install Maven 3.9+ and retry."
}

function Invoke-Maven {
    param(
        [Parameter(Mandatory = $true)][string]$MavenBin,
        [Parameter(Mandatory = $true)][string]$WorkingDir,
        [Parameter(Mandatory = $true)][string[]]$Arguments
    )
    Write-Host "[MAVEN] Running: $MavenBin $($Arguments -join ' ')" -ForegroundColor Cyan
    Push-Location -LiteralPath $WorkingDir
    try {
        & $MavenBin @Arguments
        $exitCode = $LASTEXITCODE
        if ($exitCode -ne 0) {
            throw "Maven failed with exit code $exitCode (command: mvn $($Arguments -join ' '))."
        }
    } finally {
        Pop-Location
    }
}

function Resolve-ModuleClasspathEntry {
    param(
        [Parameter(Mandatory = $true)][string]$RepoRoot,
        [Parameter(Mandatory = $true)][string]$ModuleDir,
        [Parameter(Mandatory = $true)][string]$ArtifactPrefix
    )
    $classesDir = Join-Path (Join-Path (Join-Path $RepoRoot $ModuleDir) 'target') 'classes'
    if (Test-Path -LiteralPath $classesDir -PathType Container) {
        return $classesDir
    }
    $targetDir = Join-Path (Join-Path $RepoRoot $ModuleDir) 'target'
    if (Test-Path -LiteralPath $targetDir -PathType Container) {
        $jar = Get-ChildItem -LiteralPath $targetDir -Filter "$ArtifactPrefix-*.jar" -File -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -notmatch '-(sources|javadoc|tests)\.jar$' } |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 1
        if ($null -ne $jar) {
            return $jar.FullName
        }
    }
    throw "Missing compiled classes or target JAR for module '$ModuleDir' under $targetDir. Re-run without -SkipBuild."
}

# 1. Validate parameters and locate repository root
if ([string]::IsNullOrWhiteSpace($OutDir)) {
    throw "Parameter -OutDir must not be empty."
}
if ($Seeds -lt 1) {
    throw "Parameter -Seeds must be >= 1 (received: $Seeds)."
}
if ([string]::IsNullOrWhiteSpace($Scenarios)) {
    throw "Parameter -Scenarios must not be empty."
}

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = [System.IO.Path]::GetFullPath((Join-Path (Join-Path $ScriptDir '..') '..'))
if (-not (Test-Path -LiteralPath (Join-Path $RepoRoot 'pom.xml') -PathType Leaf)) {
    throw "Could not locate CrowdOS repository root (missing pom.xml under $RepoRoot)."
}

if ([System.IO.Path]::IsPathRooted($OutDir)) {
    $ResolvedOutDir = [System.IO.Path]::GetFullPath($OutDir)
} else {
    $ResolvedOutDir = [System.IO.Path]::GetFullPath((Join-Path (Get-Location).Path $OutDir))
}

$JavaBin = Resolve-JavaCommand
$ClasspathFile = Join-Path (Join-Path (Join-Path $RepoRoot 'SimulationSystem') 'target') 'paper-repro.classpath'

Write-Host "========================================================================" -ForegroundColor Green
Write-Host "  CrowdOS One-Click Paper Reproducibility Runner (PowerShell)" -ForegroundColor Green
Write-Host "  Repo Root : $RepoRoot"
Write-Host "  Out Dir   : $ResolvedOutDir"
Write-Host "  Seed/Count: $Seed x $Seeds seed(s)"
Write-Host "  Scenarios : $Scenarios"
Write-Host "  Flags     : SkipBuild=$($SkipBuild.IsPresent), Offline=$($Offline.IsPresent)"
Write-Host "========================================================================" -ForegroundColor Green

function Resolve-OfflineM2FallbackJars {
    $m2Root = Join-Path (Join-Path $env:USERPROFILE '.m2') 'repository'
    if (-not (Test-Path -LiteralPath $m2Root -PathType Container)) {
        return @()
    }
    $relPaths = @(
        'com\fasterxml\jackson\core\jackson-databind',
        'com\fasterxml\jackson\core\jackson-core',
        'com\fasterxml\jackson\core\jackson-annotations',
        'org\slf4j\slf4j-api',
        'ch\qos\logback\logback-classic',
        'ch\qos\logback\logback-core'
    )
    $found = New-Object System.Collections.Generic.List[string]
    foreach ($rel in $relPaths) {
        $dir = Join-Path $m2Root $rel
        if (-not (Test-Path -LiteralPath $dir -PathType Container)) { continue }
        $jar = Get-ChildItem -LiteralPath $dir -Recurse -Filter '*.jar' -File -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -notmatch '-(sources|javadoc|tests)\.jar$' } |
            Sort-Object FullName -Descending |
            Select-Object -First 1
        if ($null -ne $jar) { $found.Add($jar.FullName) }
    }
    return $found.ToArray()
}

# 2. Compile SimulationSystem & upstream reactor modules + export runtime classpath
if (-not $SkipBuild) {
    $MavenBin = Resolve-MavenCommand
    $mvnCompileArgs = @('-B')
    if ($Offline) { $mvnCompileArgs += '-o' }
    $mvnCompileArgs += @('test-compile', '-pl', 'SimulationSystem', '-am')
    Invoke-Maven -MavenBin $MavenBin -WorkingDir $RepoRoot -Arguments $mvnCompileArgs
}

if (-not (Test-Path -LiteralPath $ClasspathFile -PathType Leaf)) {
    Write-Host "[BUILD] Resolving runtime classpath via Maven dependency plugin..." -ForegroundColor Yellow
    $MavenBin = Resolve-MavenCommand
    $mvnCpArgs = @('-B')
    if ($Offline) { $mvnCpArgs += '-o' }
    $mvnCpArgs += @('dependency:build-classpath', '-Dmdep.outputFile=target/paper-repro.classpath', '-DincludeScope=runtime', '-pl', 'SimulationSystem')
    try {
        Invoke-Maven -MavenBin $MavenBin -WorkingDir $RepoRoot -Arguments $mvnCpArgs
    } catch {
        Write-Host "[WARN] Maven dependency:build-classpath unavailable ($($_.Exception.Message)); falling back to ~/.m2/repository runtime JARs." -ForegroundColor Yellow
    }
}

# 3. Assemble deduplicated classpath (reactor target/classes first, preventing stale ~/.m2 or duplicate SPI)
$ReactorModules = @(
    @{ Dir = 'SimulationSystem'; Prefix = 'crowdos-simsys' },
    @{ Dir = 'ALGO';             Prefix = 'crowdos-aaas' },
    @{ Dir = 'DataService';      Prefix = 'crowdos-dataservice' },
    @{ Dir = 'kernel';           Prefix = 'crowdos-kernel' }
)

$CpList = New-Object System.Collections.Generic.List[string]
$SeenCp = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)

foreach ($mod in $ReactorModules) {
    $entry = Resolve-ModuleClasspathEntry -RepoRoot $RepoRoot -ModuleDir $mod.Dir -ArtifactPrefix $mod.Prefix
    if ($SeenCp.Add($entry)) {
        $CpList.Add($entry)
    }
}

$PathSep = [System.IO.Path]::PathSeparator
if (Test-Path -LiteralPath $ClasspathFile -PathType Leaf) {
    $RawDeps = [System.IO.File]::ReadAllText($ClasspathFile, [System.Text.Encoding]::UTF8).Trim()
    if (-not [string]::IsNullOrWhiteSpace($RawDeps)) {
        foreach ($dep in ($RawDeps -split [regex]::Escape($PathSep))) {
            $trimmed = $dep.Trim()
            if ([string]::IsNullOrWhiteSpace($trimmed)) {
                continue
            }
            $leafName = [System.IO.Path]::GetFileName($trimmed)
            # Exclude reactor sibling JARs so freshly compiled target/classes are authoritative (no duplicate SPI)
            if ($leafName -match '^crowdos-(kernel|dataservice|aaas|simsys)-.+\.jar$') {
                continue
            }
            if ($SeenCp.Add($trimmed)) {
                $CpList.Add($trimmed)
            }
        }
    }
} else {
    foreach ($jarPath in (Resolve-OfflineM2FallbackJars)) {
        if ($SeenCp.Add($jarPath)) {
            $CpList.Add($jarPath)
        }
    }
}

$Classpath = $CpList -join $PathSep

# 4. Run PaperReproRunner
Write-Host "[RUN] Invoking cn.crowdos.simsys.experiment.PaperReproRunner..." -ForegroundColor Cyan
$JavaArgs = @(
    '-Dfile.encoding=UTF-8',
    '-cp', $Classpath,
    'cn.crowdos.simsys.experiment.PaperReproRunner',
    '--out', $ResolvedOutDir,
    '--seed', "$Seed",
    '--seeds', "$Seeds",
    '--scenarios', $Scenarios
)

& $JavaBin @JavaArgs
$RunExit = $LASTEXITCODE
if ($RunExit -ne 0) {
    throw "PaperReproRunner failed with exit code $RunExit."
}

# 5. Print artifact summary
Write-Host ""
Write-Host "========================================================================" -ForegroundColor Green
Write-Host "  Paper Reproducibility Package Generated Successfully!" -ForegroundColor Green
Write-Host "  Output Directory: $ResolvedOutDir" -ForegroundColor Green
Write-Host "========================================================================" -ForegroundColor Green

$TablesDir = Join-Path $ResolvedOutDir 'tables'
$FiguresDir = Join-Path $ResolvedOutDir 'figures'
$TexCount = if (Test-Path -LiteralPath $TablesDir) { @(Get-ChildItem -LiteralPath $TablesDir -Filter '*.tex' -File).Count } else { 0 }
$SvgCount = if (Test-Path -LiteralPath $FiguresDir) { @(Get-ChildItem -LiteralPath $FiguresDir -Filter '*.svg' -File).Count } else { 0 }

Write-Host ("  - LaTeX tables  : {0} file(s) in tables\" -f $TexCount)
Write-Host ("  - SVG figures   : {0} file(s) in figures\" -f $SvgCount)
foreach ($artifact in @('references.bib', 'statistical_significance.md', 'statistical_significance.json', 'SUMMARY.md', 'MANIFEST_SHA256.txt')) {
    $p = Join-Path $ResolvedOutDir $artifact
    $status = if (Test-Path -LiteralPath $p -PathType Leaf) { 'OK' } else { 'MISSING' }
    Write-Host ("  - {0,-29}: {1}" -f $artifact, $status)
}
