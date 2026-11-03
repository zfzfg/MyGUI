# Test environment: a throwaway Purpur server and a Fabric dev client, both inside test-env/.
#   .\test-env\run.ps1 setup      downloads the Purpur build for minecraft_version, writes the configs, copies the plugin
#   .\test-env\run.ps1 server     rebuilds and copies the plugin, starts the server on localhost:25599
#   .\test-env\run.ps1 client     starts the Fabric client and joins the server
#   .\test-env\run.ps1 e2e        runs the scripted client test against a running server
#   .\test-env\run.ps1 smoke      real server without a client: fresh start, damaged data, restart. Checks the log.
#   .\test-env\run.ps1 e2e-full   starts a clean server, runs the client test, stops the server, checks the log
#   .\test-env\run.ps1 release-check   build with all tests, then smoke and e2e-full. Run before every release.
#   .\test-env\run.ps1 render -File x.json [-Values v.json]   picture of a GUI file with the real painter, in test-env\render. No server needed.
param(
    [Parameter(Mandatory)][ValidateSet('setup', 'server', 'client', 'e2e', 'smoke', 'e2e-full', 'release-check', 'render')][string] $Action,
    [string] $File,
    [string] $Values
)
$ErrorActionPreference = 'Stop'
$Root = Split-Path $PSScriptRoot -Parent
$Server = Join-Path $PSScriptRoot 'server'
$Smoke = Join-Path $PSScriptRoot 'smoke'
$Port = 25599
$Player = 'MyGuiTester'
# A new Minecraft version must not change the tests by itself: raising minecraft_version is the update
$McVersion = ((Get-Content (Join-Path $Root 'gradle.properties') | Where-Object { $_ -like 'minecraft_version=*' }) -split '=')[1]
$Gradle = Join-Path $Root 'gradlew.bat'

function Copy-Plugin {
    & $Gradle -p $Root :server-paper:build :sample-plugin:jar --console=plain
    if ($LASTEXITCODE) { throw 'Plugin build failed' }
    New-Item -ItemType Directory -Force (Join-Path $Server 'plugins') | Out-Null
    Remove-Item (Join-Path $Server 'plugins\MyGUI-Paper-*.jar') -ErrorAction SilentlyContinue
    Get-ChildItem (Join-Path $Root 'server-paper\build\libs') -Filter 'MyGUI-Paper-*.jar' |
        Where-Object { $_.Name -notlike '*-sources.jar' } | Copy-Item -Destination (Join-Path $Server 'plugins')
    # The sample plugin only ever goes to these throwaway servers. It proves class loading across plugins and the disable path.
    Remove-Item (Join-Path $Server 'plugins\MyGuiSample-*.jar') -ErrorAction SilentlyContinue
    Copy-Item (Join-Path $Root 'test-env\sample-plugin\build\libs\MyGuiSample-*.jar') (Join-Path $Server 'plugins')
}

function Write-Ops {
    # Offline-mode UUID, derived the same way the server does it
    $md5 = [Security.Cryptography.MD5]::Create().ComputeHash([Text.Encoding]::UTF8.GetBytes("OfflinePlayer:$Player"))
    $md5[6] = ($md5[6] -band 0x0f) -bor 0x30
    $md5[8] = ($md5[8] -band 0x3f) -bor 0x80
    $hex = (($md5 | ForEach-Object { $_.ToString('x2') }) -join '')
    $uuid = "$($hex.Substring(0,8))-$($hex.Substring(8,4))-$($hex.Substring(12,4))-$($hex.Substring(16,4))-$($hex.Substring(20))"
    Set-Content (Join-Path $Server 'ops.json') "[{`"uuid`":`"$uuid`",`"name`":`"$Player`",`"level`":4,`"bypassesPlayerLimit`":false}]"
}

function Setup {
    New-Item -ItemType Directory -Force $Server | Out-Null
    $api = "https://api.purpurmc.org/v2/purpur/$McVersion"
    $build = Invoke-RestMethod "$api/latest"
    $jar = Join-Path $Server 'purpur.jar'
    if (-not (Test-Path $jar) -or (Get-FileHash $jar -Algorithm MD5).Hash -ne $build.md5) {
        Invoke-WebRequest "$api/latest/download" -OutFile $jar
        if ((Get-FileHash $jar -Algorithm MD5).Hash -ne $build.md5) { throw 'Purpur download failed its checksum' }
    }
    Write-Host "Purpur $McVersion build $($build.build)"
    Set-Content (Join-Path $Server 'eula.txt') 'eula=true'
    Set-Content (Join-Path $Server 'server.properties') @(
        "server-port=$Port", 'online-mode=false', 'enforce-secure-profile=false', 'level-type=minecraft:flat',
        'spawn-protection=0', 'view-distance=4', 'simulation-distance=4', 'gamemode=creative', 'motd=MyGUI test')
    Write-Ops
    Copy-Plugin
}

# Stdout is drained into nothing because the log file holds the same lines, stdin takes console commands
function Start-TestServer([string] $Dir) {
    Remove-Item (Join-Path $Dir 'logs\latest.log') -ErrorAction SilentlyContinue
    $info = [Diagnostics.ProcessStartInfo]::new('java', '-Xms512M -Xmx2G -jar purpur.jar --nogui')
    $info.WorkingDirectory = $Dir
    $info.UseShellExecute = $false
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $process = [Diagnostics.Process]::Start($info)
    $process.BeginOutputReadLine()
    $process.BeginErrorReadLine()
    return $process
}

function Read-Log([string] $Dir) {
    $log = Join-Path $Dir 'logs\latest.log'
    if (Test-Path $log) { return Get-Content $log -Raw -Encoding UTF8 }
    return ''
}

function Wait-Log([string] $Dir, [string] $Pattern, [int] $Seconds, $Process) {
    $end = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $end) {
        if ((Read-Log $Dir) -match $Pattern) { return }
        if ($Process.HasExited) { throw "Server stopped while waiting for: $Pattern`n$(Read-Log $Dir)" }
        Start-Sleep -Milliseconds 500
    }
    throw "Timed out waiting for: $Pattern`n$(Read-Log $Dir)"
}

function Stop-TestServer($Process) {
    if ($Process.HasExited) { return }
    $Process.StandardInput.WriteLine('stop')
    $Process.StandardInput.Flush()
    if (-not $Process.WaitForExit(120000)) {
        $Process.Kill()
        throw 'Server did not stop within two minutes'
    }
}

# What must never be in the log, however broken the data is
function Assert-CleanLog([string] $Dir, [string] $Name, [switch] $WithoutMyGui) {
    $log = Read-Log $Dir
    # Bukkit logs a broken YAML file with a stack trace through our load call. That one is the expected report.
    $header = ''
    foreach ($line in $log -split "`r?`n") {
        if ($line -match '^\[\d\d:\d\d:\d\d\]') { $header = $line }
        elseif ($line -match '^\s+at .*io\.zfzfg\.' -and $header -notmatch 'Cannot load ') { throw "$Name`: a stack trace through MyGUI`n$header`n$line`n$log" }
    }
    $bad = @(
        @('Error occurred while enabling MyGUI', 'the plugin failed to enable'),
        @('Could not pass (incoming plugin message|event)', 'an event handler threw'),
        @('Could not load .*MyGUI', 'the plugin failed to load'),
        @('Unhandled exception executing command .(mygui|demo)', 'a command threw'),
        @('NoClassDefFoundError', 'a plugin could not load a class of another plugin'),
        @('demo-disabled: still registered', 'disabling the plugin left its registrations behind'))
    foreach ($entry in $bad) {
        if ($log -match $entry[0]) { throw "$Name`: $($entry[1])`n$($Matches[0])`n$log" }
    }
    if (-not $WithoutMyGui -and $log -notmatch '\[MyGUI\] Enabling MyGUI') { throw "$Name`: the plugin was not enabled`n$log" }
}

# What the sample plugin logs on every start: it found the service across class loaders, and the install went through
function Assert-Sample([string] $Log, [string] $Status, [string] $Name) {
    if ($Log -notmatch 'Found the MyGUI service') { throw "$Name`: the sample plugin found no MyGUI service`n$Log" }
    if ($Log -notmatch "installGui demo-panel: $Status") { throw "$Name`: installGui did not report $Status`n$Log" }
}

function Invoke-SmokeRun([string] $Name, [string[]] $Commands, [scriptblock] $Check, [switch] $WithoutMyGui) {
    Write-Host "Smoke: $Name"
    $process = Start-TestServer $Smoke
    try {
        Wait-Log $Smoke 'Done \(' 300 $process
        foreach ($command in $Commands) {
            $process.StandardInput.WriteLine($command)
            $process.StandardInput.Flush()
            Start-Sleep -Milliseconds 700
        }
        # A marker the console echoes, so every answer above is in the log
        $process.StandardInput.WriteLine('say smoke-end')
        $process.StandardInput.Flush()
        Wait-Log $Smoke 'smoke-end' 30 $process
    } finally {
        Stop-TestServer $process
    }
    Assert-CleanLog $Smoke $Name -WithoutMyGui:$WithoutMyGui
    if ($Check) { & $Check (Read-Log $Smoke) }
    Write-Host "Smoke: $Name passed"
}

function Invoke-Smoke {
    if (-not (Test-Path (Join-Path $Server 'purpur.jar'))) { Setup } else { Copy-Plugin }
    # A copy of the jar and its caches, so a smoke run never touches the data of the dev server
    New-Item -ItemType Directory -Force (Join-Path $Smoke 'plugins') | Out-Null
    Copy-Item (Join-Path $Server 'purpur.jar') $Smoke -Force
    Copy-Item (Join-Path $Server 'eula.txt') $Smoke -Force
    Copy-Item (Join-Path $Server 'server.properties') $Smoke -Force
    (Get-Content (Join-Path $Smoke 'server.properties')) -replace "server-port=$Port", 'server-port=25598' | Set-Content (Join-Path $Smoke 'server.properties')
    foreach ($cache in 'libraries', 'versions', 'cache') {
        $target = Join-Path $Smoke $cache
        if ((Test-Path (Join-Path $Server $cache)) -and -not (Test-Path $target)) { Copy-Item (Join-Path $Server $cache) $target -Recurse }
    }
    Remove-Item (Join-Path $Smoke 'plugins\*') -Recurse -Force -ErrorAction SilentlyContinue
    Copy-Item (Join-Path $Server 'plugins\MyGUI-Paper-*.jar') (Join-Path $Smoke 'plugins')
    Copy-Item (Join-Path $Server 'plugins\MyGuiSample-*.jar') (Join-Path $Smoke 'plugins')
    $data = Join-Path $Smoke 'plugins\MyGUI'

    Invoke-SmokeRun 'fresh start' @('mygui', 'mygui list', 'mygui reload', 'mygui info nope', 'mygui open nope', 'mygui versions nope', 'mygui bogus') {
        param($log)
        foreach ($file in 'actions.yml', 'config.yml') {
            if (-not (Test-Path (Join-Path $data $file))) { throw "fresh start: $file was not created" }
        }
        Assert-Sample $log 'INSTALLED' 'fresh start'
    }

    # Every old schema next to everything that can be damaged
    $guis = Join-Path $data 'guis'
    New-Item -ItemType Directory -Force $guis | Out-Null
    Get-ChildItem (Join-Path $Root 'common\src\test\resources\schema') -Filter 'v*.json' | Copy-Item -Destination $guis
    Set-Content (Join-Path $guis 'garbage.json') '{ nope'
    Set-Content (Join-Path $guis 'anim.json') '{"schema":6,"id":"anim","title":"","size":{"w":100,"h":100},"elements":[{"id":"a","type":"panel","rect":{"x":0,"y":0,"w":9,"h":9},"anim":{}},null]}'
    Set-Content (Join-Path $guis 'v1.meta.json') '{ nope'
    $history = Join-Path $data 'versions\hist'
    New-Item -ItemType Directory -Force $history | Out-Null
    $hist = (Get-Content (Join-Path $guis 'v6.json') -Raw) -replace '"id": "v6"', '"id": "hist"'
    Set-Content (Join-Path $guis 'hist.json') $hist
    Set-Content (Join-Path $history '1.json') ($hist -replace 'Schema 6', 'Old')
    Set-Content (Join-Path $history '2.json') $hist
    Set-Content (Join-Path $history 'index.json') '{ broken'
    New-Item -ItemType Directory -Force (Join-Path $data 'players') | Out-Null
    Set-Content (Join-Path $data 'players\00000000-0000-0000-0000-000000000001.json') '{ nope'
    Set-Content (Join-Path $data 'actions.yml') "broken: [`n  : x"
    Set-Content (Join-Path $data 'config.yml') "papi: [`n  : x"

    Invoke-SmokeRun 'damaged data' @('mygui list', 'mygui versions hist', 'mygui info hist', 'mygui reload', 'mygui list') {
        param($log)
        foreach ($id in 'v0', 'v3', 'v6', 'hist') {
            if ($log -notmatch "\b$id\b") { throw "damaged data: $id is missing from /mygui list`n$log" }
        }
        foreach ($file in '1.json', '2.json') {
            if (-not (Test-Path (Join-Path $history $file))) { throw "damaged data: version file $file is gone" }
        }
        if (-not (Test-Path (Join-Path $history 'index.broken.0.json'))) { throw 'damaged data: the broken index was not kept' }
        if ((Get-Content (Join-Path $guis 'garbage.json') -Raw).Trim() -ne '{ nope') { throw 'damaged data: a broken GUI file was changed' }
        Assert-Sample $log 'UNCHANGED' 'damaged data'
    }

    $before = Get-ChildItem $guis -File | ForEach-Object { "$($_.Name):$((Get-FileHash $_.FullName).Hash)" }
    Invoke-SmokeRun 'restart' @('mygui list') {
        param($log)
        $after = Get-ChildItem $guis -File | ForEach-Object { "$($_.Name):$((Get-FileHash $_.FullName).Hash)" }
        $diff = Compare-Object @($before) @($after)
        if ($diff) { throw "restart: starting again changed files: $($diff | Out-String)" }
        Assert-Sample $log 'UNCHANGED' 'restart'
    }

    # No plugin manager needed: the sample disables itself, then tries to claim its namespace under another name
    Invoke-SmokeRun 'plugin disabled' @('demo disable', 'mygui list', 'mygui info demo-panel', 'mygui reload', 'mygui list') {
        param($log)
        if ($log -notmatch 'demo-disabled: namespace demo is free again') { throw "plugin disabled: the namespace was not released`n$log" }
        if ($log -notmatch 'Disabling MyGuiSample') { throw "plugin disabled: the sample stayed enabled`n$log" }
        if (-not (Test-Path (Join-Path $data 'guis\demo-panel.json'))) { throw 'plugin disabled: its GUI is gone' }
    }

    # softdepend means the sample has to start without MyGUI too
    Remove-Item (Join-Path $Smoke 'plugins\MyGUI-Paper-*.jar')
    Invoke-SmokeRun 'without MyGUI' @('demo open alpha') -WithoutMyGui {
        param($log)
        if ($log -notmatch 'MyGUI not found, running without GUIs') { throw "without MyGUI: the sample did not start on its own`n$log" }
    }
    Write-Host 'Smoke test passed'
}

function Invoke-E2eFull {
    if (-not (Test-Path (Join-Path $Server 'purpur.jar'))) { Setup } else { Copy-Plugin }
    # The run takes its own rights away, and every run starts without GUIs from the last one
    Write-Ops
    Remove-Item (Join-Path $Server 'plugins\MyGUI') -Recurse -Force -ErrorAction SilentlyContinue
    $process = Start-TestServer $Server
    try {
        Wait-Log $Server 'Done \(' 300 $process
        & $Gradle -p $Root :client-mc26:runClientGameTest --console=plain
        if ($LASTEXITCODE) { throw 'The client test failed. Screenshots: client-mc26/build/run/clientGameTest/screenshots' }
    } finally {
        Stop-TestServer $process
    }
    Assert-CleanLog $Server 'e2e'
    $log = Read-Log $Server
    # What the client cannot see for itself: these ran on the server, in order
    foreach ($line in 'chain-one', 'chain-two', 'e2e-flow-clicked', 'e2e-input-5') {
        if ($log -notmatch $line) { throw "e2e: the server never ran '$line'`n$log" }
    }
    if ($log.IndexOf('chain-one') -gt $log.IndexOf('chain-two')) { throw 'e2e: the chain ran in the wrong order' }
    Assert-Sample $log 'INSTALLED' 'e2e'
    if ($log -notmatch 'demo-bump-alpha-1') { throw "e2e: the plugin action never ran`n$log" }
    if ($log -notmatch 'demo-slow-done-\d+') { throw "e2e: the slow action never finished`n$log" }
    if ($log -match 'demo-bump-alpha-2') { throw "e2e: the plugin action ran after its plugin was disabled`n$log" }
    if ($log -notmatch 'demo-disabled: namespace demo is free again') { throw "e2e: disabling the plugin kept its registrations`n$log" }
    Write-Host 'E2E test passed'
}

function Invoke-Render {
    if (-not $File) { throw 'render needs -File <gui.json>' }
    $source = (Resolve-Path $File).Path
    $out = Join-Path $PSScriptRoot "render\$([IO.Path]::GetFileNameWithoutExtension($source)).png"
    $arguments = @(':client-mc26:runClientGameTest', "-Dmygui.render.file=$source", "-Dmygui.render.out=$out", '--console=plain')
    if ($Values) { $arguments += "-Dmygui.render.values=$((Resolve-Path $Values).Path)" }
    & $Gradle -p $Root @arguments
    if ($LASTEXITCODE) { throw 'The render run failed' }
    Write-Host "Picture: $out"
}

switch ($Action) {
    'setup' { Setup }
    'server' {
        if (-not (Test-Path (Join-Path $Server 'purpur.jar'))) { Setup } else { Copy-Plugin }
        Push-Location $Server
        try { & java -Xms1G -Xmx2G -jar purpur.jar --nogui } finally { Pop-Location }
    }
    'client' { & $Gradle -p $Root :client-mc26:runClient --console=plain }
    'e2e' { & $Gradle -p $Root :client-mc26:runClientGameTest --console=plain }
    'render' { Invoke-Render }
    'smoke' { Invoke-Smoke }
    'e2e-full' { Invoke-E2eFull }
    'release-check' {
        & $Gradle -p $Root build coverageReport --console=plain
        if ($LASTEXITCODE) { throw 'Build failed' }
        Invoke-Smoke
        Invoke-E2eFull
        Write-Host 'Release check passed'
    }
}
