param([Parameter(Mandatory)][string]$Core, [string]$JavaHome=$env:JAVA_HOME)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/..").Path
$work=Join-Path $root ("work/build-" + [guid]::NewGuid().ToString('N'))
$classes="$work/classes"
$asm='modules/agent/asm-9.1.jar;modules/agent/asm-tree-9.1.jar'
$api=('starfarer.api','lwjgl','lwjgl_util','log4j-1.2.9','json','janino','commons-compiler','xstream-1.4.10' | ForEach-Object { "$Core/$_.jar" }) -join ';'
function Invoke-BuildTool([string]$Tool) {
    & "$JavaHome/bin/$Tool.exe" @args
    if ($LASTEXITCODE) { throw "$Tool failed ($LASTEXITCODE)" }
}
Push-Location $root
try {
    New-Item -ItemType Directory -Path $classes,"$work/tools",'out/starsector-core' -Force | Out-Null
    $compile=@('--release','17','-encoding','UTF-8','-proc:none')
    Invoke-BuildTool javac @compile -cp $asm -d "$work/tools" tools/Overlay.java
    Get-ChildItem modules/agent/src,modules/proxy/src,modules/renderer/src -Filter '*.java' -Recurse |
        ForEach-Object { '"'+$_.FullName.Replace('\','/')+'"' } | Sort-Object | Set-Content "$work/sources" -Encoding utf8NoBOM
    Invoke-BuildTool javac @compile -g -cp "$asm;$api" -d $classes "@$work/sources"
    foreach ($file in 'bridge/context/debug/disable_order.txt','debug/samplers/fr.bat.attach','debug/samplers/fr.vmparams.attach','debug/samplers/jdk.url') {
        $name="com/genir/renderer/$file"
        Copy-Item "modules/renderer/src/$name" "$classes/$name"
    }
    $extensions='AudioAllocation','BufferNames','DeferredDDS','LoadingQueue','Mipmap','NormalMaps' | ForEach-Object {"src/$_.java"}
    Invoke-BuildTool javac @compile '-g:none' -cp "$asm;$classes;$api;$Core/fs.common_obf.jar;$Core/starfarer_obf.jar" -d $classes @extensions
    Invoke-BuildTool java -cp "$work/tools;$asm" Overlay $classes starsector-core
    Invoke-BuildTool jar --create --file out/starsector-core/fr.jar --manifest modules/agent/MANIFEST.MF --date 2000-01-01T00:00:00Z -C $classes com/genir -C modules/agent asm-9.1.jar -C modules/agent asm-tree-9.1.jar
} finally {
    Pop-Location
}
