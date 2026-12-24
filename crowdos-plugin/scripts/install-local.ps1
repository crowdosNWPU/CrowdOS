<#
.SYNOPSIS
    Installs the CrowdOS Antigravity/MCP plugin bundle into the local user plugin directory.

.DESCRIPTION
    Verifies that crowdos-cli/target/crowdos-cli-1.6.0.jar has been built, copies the
    crowdos-plugin bundle into %USERPROFILE%\.gemini\config\plugins\crowdos (or a custom
    -TargetDir), and resolves ${CROWDOS_CLI_JAR} in the installed mcp_config.json to the
    exact absolute Fat JAR path with valid JSON escaping.

.PARAMETER JarPath
    Optional override path to crowdos-cli-1.6.0.jar. Defaults to
    <repo-root>\crowdos-cli\target\crowdos-cli-1.6.0.jar.

.PARAMETER TargetDir
    Optional override destination directory. Defaults to
    %USERPROFILE%\.gemini\config\plugins\crowdos.

.EXAMPLE
    .\crowdos-plugin\scripts\install-local.ps1

.EXAMPLE
    .\crowdos-plugin\scripts\install-local.ps1 -JarPath D:\CrowdOS_Code\CrowdOS\crowdos-cli\target\crowdos-cli-1.6.0.jar
#>
[CmdletBinding()]
param(
    [string]$JarPath = '',
    [string]$TargetDir = ''
)

$ErrorActionPreference = 'Stop'

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$PluginSourceDir = [System.IO.Path]::GetFullPath((Join-Path $ScriptDir '..'))
$RepoRoot = [System.IO.Path]::GetFullPath((Join-Path $PluginSourceDir '..'))

if ([string]::IsNullOrWhiteSpace($JarPath)) {
    $JarPath = Join-Path $RepoRoot 'crowdos-cli\target\crowdos-cli-1.6.0.jar'
}
$ResolvedJarPath = [System.IO.Path]::GetFullPath($JarPath)

if (-not (Test-Path -LiteralPath $ResolvedJarPath -PathType Leaf)) {
    Write-Error @"
CrowdOS CLI Fat JAR not found at:
  $ResolvedJarPath

Build it first from the CrowdOS repository root:
  cd "$RepoRoot"
  mvn -B package -pl crowdos-cli -am
"@
    exit 1
}

if ([string]::IsNullOrWhiteSpace($TargetDir)) {
    $TargetDir = Join-Path $env:USERPROFILE '.gemini\config\plugins\crowdos'
}
$ResolvedTargetDir = [System.IO.Path]::GetFullPath($TargetDir)

Write-Host "Installing CrowdOS plugin..."
Write-Host "  Source : $PluginSourceDir"
Write-Host "  Target : $ResolvedTargetDir"
Write-Host "  CLI JAR: $ResolvedJarPath"

if (-not (Test-Path -LiteralPath $ResolvedTargetDir)) {
    New-Item -ItemType Directory -Path $ResolvedTargetDir -Force | Out-Null
}

# Copy publishable plugin files and directories (exclude installer scripts from installed bundle)
$BundleItems = @(
    'plugin.json',
    'README.md',
    'mcp_config.json',
    'assets',
    'skills',
    'agents',
    'rules'
)

foreach ($item in $BundleItems) {
    $srcPath = Join-Path $PluginSourceDir $item
    if (-not (Test-Path -LiteralPath $srcPath)) {
        Write-Error "Missing expected plugin file or directory: $srcPath"
        exit 1
    }
    $dstPath = Join-Path $ResolvedTargetDir $item
    if (Test-Path -LiteralPath $dstPath) {
        Remove-Item -LiteralPath $dstPath -Recurse -Force
    }
    Copy-Item -LiteralPath $srcPath -Destination $dstPath -Recurse -Force
}

# Resolve ${CROWDOS_CLI_JAR} via JSON round-trip so Windows backslashes are properly escaped
$InstalledMcpPath = Join-Path $ResolvedTargetDir 'mcp_config.json'
$McpRaw = [System.IO.File]::ReadAllText($InstalledMcpPath, [System.Text.Encoding]::UTF8)
$McpObj = $McpRaw | ConvertFrom-Json

if ($null -eq $McpObj.mcpServers -or $null -eq $McpObj.mcpServers.'crowdos-mcp') {
    Write-Error "Unexpected mcp_config.json schema: missing mcpServers.crowdos-mcp"
    exit 1
}

$OriginalArgs = @($McpObj.mcpServers.'crowdos-mcp'.args)
$ResolvedArgs = @()
foreach ($arg in $OriginalArgs) {
    if ($arg -is [string]) {
        $ResolvedArgs += $arg.Replace('${CROWDOS_CLI_JAR}', $ResolvedJarPath)
    } else {
        $ResolvedArgs += $arg
    }
}
$McpObj.mcpServers.'crowdos-mcp'.args = $ResolvedArgs

$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$UpdatedMcpJson = ($McpObj | ConvertTo-Json -Depth 10) + "`n"
[System.IO.File]::WriteAllText($InstalledMcpPath, $UpdatedMcpJson, $Utf8NoBom)

# Self-verify both installed JSON manifests parse cleanly
$null = [System.IO.File]::ReadAllText((Join-Path $ResolvedTargetDir 'plugin.json'), [System.Text.Encoding]::UTF8) | ConvertFrom-Json
$VerifiedMcp = [System.IO.File]::ReadAllText($InstalledMcpPath, [System.Text.Encoding]::UTF8) | ConvertFrom-Json

Write-Host ""
Write-Host "CrowdOS plugin installed successfully!" -ForegroundColor Green
Write-Host "  Plugin manifest : $(Join-Path $ResolvedTargetDir 'plugin.json')"
Write-Host "  MCP server      : crowdos-mcp -> $($VerifiedMcp.mcpServers.'crowdos-mcp'.command) $($VerifiedMcp.mcpServers.'crowdos-mcp'.args -join ' ')"
Write-Host ""
Write-Host "Next steps:"
Write-Host "  1. Open Antigravity -> Customizations / Plugins and verify 'CrowdOS' (dir: crowdos) is enabled."
Write-Host "  2. Refresh the plugin list (or restart the desktop app if the UI cache has not picked up the new folder yet)."
