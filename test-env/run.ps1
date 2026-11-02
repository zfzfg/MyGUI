# Test environment: a throwaway Purpur server and a Fabric dev client, both inside test-env/.
#   .\test-env\run.ps1 setup    downloads the newest Purpur build, writes the configs, copies the plugin
#   .\test-env\run.ps1 server   rebuilds and copies the plugin, starts the server on localhost:25599
#   .\test-env\run.ps1 client   starts the Fabric client and joins the server
#   .\test-env\run.ps1 e2e      runs the scripted client test against a running server
param([Parameter(Mandatory)][ValidateSet('setup', 'server', 'client', 'e2e')][string] $Action)
$ErrorActionPreference = 'Stop'
$Root = Split-Path $PSScriptRoot -Parent
$Server = Join-Path $PSScriptRoot 'server'
$Port = 25599
$Player = 'MyGuiTester'

function Copy-Plugin {
    & (Join-Path $Root 'gradlew.bat') -p $Root :server-paper:build --console=plain
    if ($LASTEXITCODE) { throw 'Plugin build failed' }
    New-Item -ItemType Directory -Force (Join-Path $Server 'plugins') | Out-Null
    Remove-Item (Join-Path $Server 'plugins\MyGUI-Paper-*.jar') -ErrorAction SilentlyContinue
    Get-ChildItem (Join-Path $Root 'server-paper\build\libs') -Filter 'MyGUI-Paper-*.jar' |
        Where-Object { $_.Name -notlike '*-sources.jar' } | Copy-Item -Destination (Join-Path $Server 'plugins')
}

function Setup {
    New-Item -ItemType Directory -Force $Server | Out-Null
    $api = 'https://api.purpurmc.org/v2/purpur'
    $version = (Invoke-RestMethod $api).versions[-1]
    $build = Invoke-RestMethod "$api/$version/latest"
    $jar = Join-Path $Server 'purpur.jar'
    if (-not (Test-Path $jar) -or (Get-FileHash $jar -Algorithm MD5).Hash -ne $build.md5) {
        Invoke-WebRequest "$api/$version/latest/download" -OutFile $jar
        if ((Get-FileHash $jar -Algorithm MD5).Hash -ne $build.md5) { throw 'Purpur download failed its checksum' }
    }
    Write-Host "Purpur $version build $($build.build)"
    Set-Content (Join-Path $Server 'eula.txt') 'eula=true'
    Set-Content (Join-Path $Server 'server.properties') @(
        "server-port=$Port", 'online-mode=false', 'enforce-secure-profile=false', 'level-type=minecraft:flat',
        'spawn-protection=0', 'view-distance=4', 'simulation-distance=4', 'gamemode=creative', 'motd=MyGUI test')
    # Offline-mode UUID, derived the same way the server does it
    $md5 = [Security.Cryptography.MD5]::Create().ComputeHash([Text.Encoding]::UTF8.GetBytes("OfflinePlayer:$Player"))
    $md5[6] = ($md5[6] -band 0x0f) -bor 0x30
    $md5[8] = ($md5[8] -band 0x3f) -bor 0x80
    $hex = (($md5 | ForEach-Object { $_.ToString('x2') }) -join '')
    $uuid = "$($hex.Substring(0,8))-$($hex.Substring(8,4))-$($hex.Substring(12,4))-$($hex.Substring(16,4))-$($hex.Substring(20))"
    Set-Content (Join-Path $Server 'ops.json') "[{`"uuid`":`"$uuid`",`"name`":`"$Player`",`"level`":4,`"bypassesPlayerLimit`":false}]"
    Copy-Plugin
}

switch ($Action) {
    'setup' { Setup }
    'server' {
        if (-not (Test-Path (Join-Path $Server 'purpur.jar'))) { Setup } else { Copy-Plugin }
        Push-Location $Server
        try { & java -Xms1G -Xmx2G -jar purpur.jar --nogui } finally { Pop-Location }
    }
    'client' { & (Join-Path $Root 'gradlew.bat') -p $Root :client-mc26:runClient --console=plain }
    'e2e' { & (Join-Path $Root 'gradlew.bat') -p $Root :client-mc26:runClientGameTest --console=plain }
}
