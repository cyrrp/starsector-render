param([Parameter(Mandatory)][string]$Core,[string]$JavaHome=$env:JAVA_HOME,[switch]$WithGL)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/..").Path
$game=(Resolve-Path $Core).Path
$work=Join-Path $root ("work/test-" + [guid]::NewGuid().ToString('N'))
$fr=(Resolve-Path "$root/out/starsector-core/fr.jar").Path
$version=(Get-Content "$root/fr.version.txt" -Raw).Trim()
function Invoke-TestJava {
    & "$JavaHome/bin/java.exe" @args
    if ($LASTEXITCODE) { throw "Test failed ($LASTEXITCODE)" }
}
New-Item -ItemType Directory -Path $work | Out-Null
New-Item -ItemType HardLink -Path "$work/starfarer_obf.jar" -Target "$game/starfarer_obf.jar" | Out-Null
'log4j.rootLogger=OFF' | Set-Content "$work/logs.properties" -Encoding ascii
Push-Location $work
try {
    & "$JavaHome/bin/javac.exe" --release 17 -proc:none -cp $fr -d hud "$root/test/HudTest.java"
    if ($LASTEXITCODE) { throw 'HUD test compilation failed' }
    Invoke-TestJava -cp "$work/hud;$fr" com.genir.renderer.overrides.render.font.HudTest
    & "$JavaHome/bin/javac.exe" --release 17 -proc:none -cp $fr -d hud "$root/test/DetailTest.java"
    if ($LASTEXITCODE) { throw 'Combat detail test compilation failed' }
    Invoke-TestJava -cp "$work/hud;$fr" com.genir.renderer.overrides.DetailTest
    foreach ($suite in 'bar','mip','normals','receipts') {
        $cp="$work/$suite;$fr;$game/*"
        $sources=(Get-ChildItem "$root/test/common/*.java","$root/test/$suite/*.java").FullName
        if ($suite -in 'normals','receipts') { $sources += "$root/test/bar/GL30.java" }
        & "$JavaHome/bin/javac.exe" --release 17 -proc:none -cp $cp -d $suite @sources
        if ($LASTEXITCODE) { throw "$suite compilation failed" }
        $vm=@('-XX:ActiveProcessorCount=2','-Xmx224m','-Xverify:all','-Djava.awt.headless=true',"-Djava.io.tmpdir=$work","-Duser.home=$work",'-Dlog4j.configuration=file:logs.properties',"-javaagent:$fr",'-cp',$cp)
        switch ($suite) {
            bar {
                Invoke-TestJava @vm Smoke $version
                Invoke-TestJava @vm Names
                Invoke-TestJava @vm QueueTest
                Invoke-TestJava @vm Effects
                Invoke-TestJava @vm Flames
                Invoke-TestJava @vm '-Dfr.flames=false' Flames
            }
            mip {
                Invoke-TestJava @vm Check none
                Invoke-TestJava @vm '-Dfr.generateMipmap=true' Check all
            }
            normals { Invoke-TestJava @vm Normals }
            receipts { Invoke-TestJava @vm Receipts }
        }
    }
    if ($WithGL) {
        $miko=Join-Path $game '../mikohime'
        $cp="$work/quads;$fr;$miko/lwjgl.jar;$miko/lwjgl_util.jar;$game/log4j-1.2.9.jar;$game/starfarer.api.jar;$game/fs.common_obf.jar;$game/starfarer_obf.jar"
        # Compiled without the game JARs, which contain a class named com.fs.graphics.String.
        & "$JavaHome/bin/javac.exe" --release 17 -proc:none -d quads "$root/modules/proxy/src/com/fs/graphics/TextureHandler.java"
        if ($LASTEXITCODE) { throw 'Texture stub compilation failed' }
        & "$JavaHome/bin/javac.exe" --release 17 -proc:none -cp $cp -d quads "$root/test/QuadTest.java"
        if ($LASTEXITCODE) { throw 'Quad test compilation failed' }
        Invoke-TestJava --enable-native-access=ALL-UNNAMED "-Djava.library.path=$miko/windows" '-Dfr.gpu=true' -cp $cp com.genir.renderer.bridge.context.QuadTest
        Invoke-TestJava --enable-native-access=ALL-UNNAMED "-Djava.library.path=$miko/windows" '-Dfr.gpu=true' '-Dfr.gpu.cull=true' -cp $cp com.genir.renderer.bridge.context.QuadTest
        Invoke-TestJava --enable-native-access=ALL-UNNAMED "-Djava.library.path=$miko/windows" '-Dfr.gpu=true' '-Dfr.gpu.cull=true' '-Dfr.gpu.stats=true' '-Dfr.atlas=true' '-Dfr.atlas.pageSize=64' '-Dfr.atlas.cache=cache' -cp $cp com.genir.renderer.bridge.context.QuadTest
        Invoke-TestJava --enable-native-access=ALL-UNNAMED "-Djava.library.path=$miko/windows" '-Dfr.gpu=true' '-Dfr.gpu.stats=true' '-Dfr.atlas=true' '-Dfr.atlas.pageSize=64' '-Dfr.atlas.cache=cache' -cp $cp com.genir.renderer.bridge.context.QuadTest
    }
} finally {
    Pop-Location
    Remove-Item -LiteralPath "$work/starfarer_obf.jar"
}
