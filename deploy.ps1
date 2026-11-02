# Copies the MyGUI jars from JARS/ into the Modrinth profile and the Purpur server.
# Older MyGUI jars in those folders are removed first, so a version bump does not leave two copies.
# The Purpur data folder plugins/MyGUI is deleted. Other plugins and mods stay.
# Run from anywhere:  powershell -ExecutionPolicy Bypass -File .\deploy.ps1

$ErrorActionPreference = 'Stop'

$Root = $PSScriptRoot
$ClientSource = Join-Path $Root 'JARS\Client'
$ServerSource = Join-Path $Root 'JARS\Server'
$ModsDir = 'C:\Users\zfzfg\AppData\Roaming\ModrinthApp\profiles\Sterra\mods'
$PluginsDir = 'Z:\minecraftserver\purpur2\plugins'
$PluginDataDir = Join-Path $PluginsDir 'MyGUI'

function Copy-MyGuiJars {
    param(
        [Parameter(Mandatory)] [string] $SourceDir,
        [Parameter(Mandatory)] [string] $DestDir,
        [Parameter(Mandatory)] [string] $Pattern
    )

    if (-not (Test-Path -LiteralPath $SourceDir)) {
        throw "Quellordner fehlt: $SourceDir"
    }
    if (-not (Test-Path -LiteralPath $DestDir)) {
        throw "Zielordner fehlt: $DestDir"
    }

    $incoming = @(Get-ChildItem -LiteralPath $SourceDir -Filter $Pattern -File |
        Where-Object { $_.Name -notlike '*-sources.jar' })
    if ($incoming.Count -eq 0) {
        throw "Keine Jar fuer '$Pattern' in $SourceDir"
    }

    $existing = @(Get-ChildItem -LiteralPath $DestDir -Filter $Pattern -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike '*-sources.jar' })
    foreach ($old in $existing) {
        Remove-Item -LiteralPath $old.FullName -Force
        Write-Host "Entfernt  $($old.FullName)"
    }

    foreach ($jar in $incoming) {
        $target = Join-Path $DestDir $jar.Name
        Copy-Item -LiteralPath $jar.FullName -Destination $target -Force
        Write-Host "Kopiert  $($jar.Name) -> $DestDir"
    }
}

Write-Host 'MyGUI wird ausgeliefert.'
Write-Host ''

Copy-MyGuiJars -SourceDir $ClientSource -DestDir $ModsDir -Pattern 'MyGUI-Fabric-*.jar'
Copy-MyGuiJars -SourceDir $ServerSource -DestDir $PluginsDir -Pattern 'MyGUI-Paper-*.jar'

if (Test-Path -LiteralPath $PluginDataDir) {
    Remove-Item -LiteralPath $PluginDataDir -Recurse -Force
    Write-Host "Geloescht $PluginDataDir"
} else {
    Write-Host "Kein Datenordner vorhanden: $PluginDataDir"
}

Write-Host ''
Write-Host 'Fertig. Starte den Client und den Server neu, damit die neuen Jars geladen werden.'
