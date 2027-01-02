param(
    [Parameter(Mandatory)][string]$Game,
    [Parameter(Mandatory)][string]$Run,
    [string]$Agent,
    [string]$XCore,
    [ValidateSet('ULTRA','PERFORMANCE','CUSTOM')][string]$Preset,
    [ValidateRange(15,300)][int]$Seconds=45,
    [ValidatePattern('^(800|810|1200|1600|2000)(,(1200|1600|2000))*$')][string]$DP='1200,1600,2000',
    [string]$JavaHome=$env:JAVA_HOME,
    [string[]]$Options=@(),
    [switch]$PrepareOnly
)
$ErrorActionPreference='Stop'
if ($Run -notmatch '^[\w-]+$') { throw 'Choose a simple run name' }
$previous = 0
foreach ($size in $DP.Split(',')) {
    if ([int]$size -le $previous) { throw 'Benchmark stages must increase' }
    $previous = [int]$size
}
$root=(Resolve-Path "$PSScriptRoot/../..").Path
$core=(Resolve-Path "$Game/starsector-core").Path
if (!$Agent) { $Agent="$core/fr.jar" }
$fr=(Resolve-Path $Agent).Path.Replace('\','/')
$out="$root/work/bench/$Run".Replace('\','/')
if (Test-Path "$out/pid.txt") { throw 'Use a fresh run name' }
$mod="$out/mods/bench"
foreach($sub in @('saves','screenshots','logs','mods/bench/data/config','classes')) {
    New-Item -ItemType Directory -Force -Path "$out/$sub" | Out-Null
}
if (!$XCore) { $XCore = "$Game/mods/xCORE" }
New-Item -ItemType Directory -Force -Path "$out/mods/xCORE" | Out-Null
foreach ($part in 'agent','jars','mod_info.json','data') {
    Copy-Item -LiteralPath "$XCore/$part" -Destination "$out/mods/xCORE" -Recurse
}
if (Test-Path "$Game/saves/common/xCORE") {
    New-Item -ItemType Directory -Force -Path "$out/saves/common" | Out-Null
    Copy-Item -LiteralPath "$Game/saves/common/xCORE" -Destination "$out/saves/common" -Recurse
}
if (Test-Path "$Game/mods/xCORE/profiles") {
    Copy-Item -LiteralPath "$Game/mods/xCORE/profiles" -Destination "$out/mods/xCORE" -Recurse
}
$mods = @('xcore','frbench')
if ($Preset) {
    foreach ($library in 'LazyLib','LunaLib') {
        Copy-Item -LiteralPath "$Game/mods/$library" -Destination "$out/mods/$library" -Recurse
    }
    $mods = @('lw_lazylib','lunalib') + $mods
    New-Item -ItemType Directory -Force -Path "$out/saves/common/LunaSettings" | Out-Null
    @{xcoreDetail=$Preset; xcoreThreadMode='Adaptive'} | ConvertTo-Json | Set-Content "$out/saves/common/LunaSettings/xcore.json.data" -Encoding utf8NoBOM
}
@{enabledMods=$mods} | ConvertTo-Json | Set-Content "$out/mods/enabled_mods.json" -Encoding ascii
'{"id":"frbench","name":"Carrier benchmark","description":"Windowed rendering test","author":"mordzerat","version":"1.0.0","gameVersion":"0.98.5a-RC10","jars":["bench.jar"]}' | Set-Content "$mod/mod_info.json" -Encoding ascii
'{"vsync":false,"fps":300,"maxCombatZoom":5}' | Set-Content "$mod/data/config/settings.json" -Encoding ascii
$mission="$mod/data/missions/frcarriers"
New-Item -ItemType Directory -Force -Path $mission | Out-Null
@('mission,','frcarriers,') | Set-Content "$mod/data/missions/mission_list.csv" -Encoding ascii
'{"title":"Carrier benchmark","difficulty":"HARD","icon":"icon.png","background":"graphics/backgrounds/background4.jpg"}' | Set-Content "$mission/descriptor.json" -Encoding ascii
"Windowed test ($DP DP). Deploy the Condor and let the benchmark run." | Set-Content "$mission/mission_text.txt" -Encoding ascii
Copy-Item "$PSScriptRoot/MissionDefinition.java" $mission
Add-Type -AssemblyName System.Drawing
$bitmap=[Drawing.Bitmap]::new(100,100)
$canvas=[Drawing.Graphics]::FromImage($bitmap)
$canvas.Clear([Drawing.Color]::MidnightBlue)
foreach ($i in 1..5) { $canvas.FillRectangle([Drawing.Brushes]::Turquoise, 16*$i, 90-14*$i, 10, 14*$i) }
$bitmap.Save("$mission/icon.png",[Drawing.Imaging.ImageFormat]::Png)
$canvas.Dispose()
$bitmap.Dispose()
& "$JavaHome/bin/javac.exe" -proc:none -d "$out/classes" -cp "$core/starfarer.api.jar;$core/lwjgl_util.jar;$core/lwjgl.jar" "$PSScriptRoot/Carriers.java"
if ($LASTEXITCODE) { throw 'Benchmark compilation failed' }
& "$JavaHome/bin/jar.exe" --create --file "$mod/bench.jar" -C "$out/classes" .
if ($LASTEXITCODE) { throw 'Benchmark packaging failed' }
& "$JavaHome/bin/javac.exe" -proc:none -d "$out/meter" "$PSScriptRoot/Meter.java"
if ($LASTEXITCODE) { throw 'Meter compilation failed' }
'Premain-Class: Meter' | Set-Content "$out/manifest" -Encoding ascii
& "$JavaHome/bin/jar.exe" --create --file "$out/meter.jar" --manifest "$out/manifest" -C "$out/meter" .
if ($LASTEXITCODE) { throw 'Meter packaging failed' }
$arguments=@('-DlaunchDirect=true','-DstartRes=1600x900','-DstartFS=false','-DstartSound=false',('"-Dfr.bench.dir='+$out+'"'),"-Dfr.bench.dp=$DP","-Dfr.bench.seconds=$Seconds",('"-javaagent:'+$out+'/meter.jar"')) + $Options
$agentSet=$false
$classpathSet=$false
$pathsSet=@{}
foreach ($line in (Get-Content -LiteralPath "$Game/Miko_Simple.txt")) {
    # Only the options selected for this run should influence the baseline.
    if ($line -match 'AFAPAgent|^-Xlog:gc=|^\s*#|^\s*"?-D(fr\.|(startFS|startSound|startRes|launchDirect)=)') { continue }
    if ($line -match '^-Dcom\.fs\.starfarer\.settings\.paths\.(saves|screenshots|mods|logs)=') {
        $pathsSet[$Matches[1]]=$true
        $line = '"' + $Matches[0] + "$out/" + $Matches[1] + '"'
    }
    if ($line -eq '-javaagent:fr.jar') {
        $line = '"-javaagent:'+$fr+'"'
        $agentSet=$true
    } elseif ($line -match 'javaagent:' -and $line -notmatch '/logging\.jar') {
        throw 'This benchmark expects Mikohime with FR and no additional agents except logging and AFAP'
    }
    if ($line.StartsWith('-classpath fr.jar;')) {
        $line = $line.Replace('fr.jar;',('"'+$fr+'";'))
        $classpathSet=$true
    }
    $arguments += $line
}
if (!$agentSet -or !$classpathSet -or $pathsSet.Count -ne 4) { throw 'Unsupported Mikohime format. Check that Fast Rendering is enabled.' }
$arguments | Set-Content "$out/args.txt" -Encoding utf8NoBOM
if ($PrepareOnly) { return }
$process=Start-Process -FilePath "$JavaHome/bin/javaw.exe" -WorkingDirectory $core -ArgumentList ('"@'+$out+'/args.txt"') -RedirectStandardOutput "$out/stdout.log" -RedirectStandardError "$out/stderr.log" -WindowStyle Normal -PassThru
$process.Id | Set-Content "$out/pid.txt"
Write-Output "$Run pid $($process.Id)"
