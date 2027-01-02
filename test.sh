#!/usr/bin/env bash
set -euo pipefail
games=$(realpath "$1")
spp=${2:-}
if [[ -n $spp ]]; then spp=$(realpath "$spp"); fi
cd "$(dirname "$0")"
version=$(<fr.version.txt)
ulimit -c 0
for platform in linux starsector-core;do
 game=$games/$platform
 dir=$(mktemp -d)
 fr=$dir/fr.jar
 cp "out/$platform/fr.jar" "$fr"
 trap 'rm -rf "$dir"' EXIT
 ln -s "$game/starfarer_obf.jar" "$dir/"
 echo 'log4j.rootLogger=OFF' > "$dir/logs.properties"
 extra=()
 if [[ -n $spp ]]; then
  mkdir -p "$dir/mod/agent"
  cp "$spp/agent/StarsectorPrepatcherAgent.jar" "$dir/mod/agent/"
  cp "$spp/prepatcher.properties" "$dir/mod/"
  extra=(-javaagent:mod/agent/StarsectorPrepatcherAgent.jar)
 fi
 if [[ $platform == linux ]]; then
  cp="$dir/dds:$fr:$game/*"
  javac --release 17 -proc:none -cp "$cp" -d "$dir/dds" test/dds/*.java
  for root in "./моды" "$dir/absolute mods"; do
   (cd "$dir"; timeout 15 java -Xverify:all -Djava.awt.headless=true -Djava.io.tmpdir="$dir" -Duser.home="$dir" \
      -Dlog4j.configuration=file:logs.properties -Dcom.fs.starfarer.settings.paths.mods="$root" -cp "$cp" DDSPaths)
  done
 fi
 for suite in bar mip receipts normals;do
  cp="$dir/$suite:$fr:$game/*"
  files=(test/common/*.java test/"$suite"/*.java)
  if [[ $suite == receipts || $suite == normals ]];then files+=(test/bar/GL30.java); fi
  javac --release 17 -proc:none -cp "$cp" -d "$dir/$suite" "${files[@]}"
  jvm=(timeout 15 java -XX:ActiveProcessorCount=2 -Xmx224m -Xverify:all -Djava.awt.headless=true -Djava.io.tmpdir="$dir" -Duser.home="$dir" -Dlog4j.configuration=file:logs.properties "-javaagent:$fr" "${extra[@]}" -cp "$cp")
  if [[ $suite == bar ]];then
    (cd "$dir"; "${jvm[@]}" Smoke "$version"; "${jvm[@]}" Names; "${jvm[@]}" QueueTest
      "${jvm[@]}" Effects; "${jvm[@]}" Flames; "${jvm[@]}" -Dfr.flames=false Flames)
  elif [[ $suite == normals ]];then
    (cd "$dir"; "${jvm[@]}" Normals)
  elif [[ $suite == receipts ]];then
    (cd "$dir"; "${jvm[@]}" Receipts)
  else
    (cd "$dir"; "${jvm[@]}" Check none; "${jvm[@]}" -Dfr.generateMipmap=true Check all)
  fi
 done
 rm -rf "$dir"
 trap - EXIT
done
