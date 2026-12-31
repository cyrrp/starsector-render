#!/usr/bin/env bash
# Build the two Fast Rendering agents with a JDK 17 toolchain.
set -euo pipefail
game=$(realpath "${1:?Pass the directory containing Starsector 0.98.5a-RC10 JARs}")
cd "$(dirname "$0")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
asm=modules/agent/asm-9.1.jar:modules/agent/asm-tree-9.1.jar
api="$game/starfarer.api.jar:$game/lwjgl.jar:$game/lwjgl_util.jar:$game/log4j-1.2.9.jar:$game/json.jar"
api="$api:$game/janino.jar:$game/commons-compiler.jar:$game/xstream-1.4.10.jar"
compile=(javac --release 17 -encoding UTF-8 -proc:none)
"${compile[@]}" -cp "$asm" -d "$work/tools" tools/Overlay.java
for platform in starsector-core linux; do
    renderer=modules/renderer/src
    debug=-g
    if [[ $platform == linux ]]; then
        # The portable build predates the Windows-only GL assertions.
        renderer="$work/renderer"
        cp -R modules/renderer/src "$renderer"
        portable=0b8018208be80761d792fff7ccf38f3c09e852b5
        # Keep the current Context.java so both agents close quads before display teardown.
        path=com/genir/renderer/bridge/commands/GL32.java
        git show "$portable:modules/renderer/src/$path" > "$renderer/$path"
        # Keep the current batching methods while removing the Windows-only
        # client-array assertions. Fail the build on conflicting source changes.
        path=com/genir/renderer/bridge/context/VertexInterceptor.java
        git show "a64b8296c3cd33078a89a3110fcebb668385c36a:modules/renderer/src/$path" > "$work/base.java"
        git show "$portable:modules/renderer/src/$path" > "$work/portable.java"
        git merge-file "$renderer/$path" "$work/base.java" "$work/portable.java"
        patch -s -d "$renderer" -p1 < tools/linux-loading-bar.patch
        debug=-g:lines,source
    fi
    classes="$work/$platform"
    mapfile -t sources < <(find modules/{agent,proxy}/src "$renderer" -name '*.java' | LC_ALL=C sort)
    "${compile[@]}" "$debug" -cp "$asm:$api" -d "$classes" "${sources[@]}"
    extensions=(src/*.java)
    if [[ $platform == starsector-core ]]; then
        for path in bridge/context/debug/disable_order.txt debug/samplers/{fr.bat.attach,fr.vmparams.attach,jdk.url}; do
            file=com/genir/renderer/$path
            install -Dm644 "$renderer/$file" "$classes/$file"
        done
        extensions=(src/{AudioAllocation,BufferNames,DeferredDDS,LoadingQueue,Mipmap,NormalMaps}.java)
    fi
    "${compile[@]}" -g:none -cp "$asm:$classes:$api:$game/fs.common_obf.jar:$game/starfarer_obf.jar" -d "$classes" "${extensions[@]}"
    java -cp "$work/tools:$asm" Overlay "$classes" "$platform"
    mkdir -p "out/$platform"
    # Compile-time API proxies and build tools never enter the agent.
    jar --create --file "out/$platform/fr.jar" --manifest modules/agent/MANIFEST.MF \
        --date 2000-01-01T00:00:00Z -C "$classes" com/genir \
        -C modules/agent asm-9.1.jar -C modules/agent asm-tree-9.1.jar
done
