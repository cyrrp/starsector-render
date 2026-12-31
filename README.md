# Fast Rendering for Starsector · GPU experiment

This experimental fork starts from [cyrrp's v1.1.1](https://github.com/cyrrp/starsector-render/tree/v1.1.1) of Genir's Fast Rendering. It adds optional OpenGL instancing for compatible sprites and particle groups. The original path remains the default. The Windows build logs `v1.2.0-rc.1` and upstream's compact game label displays `FR2.0-rc.1`.

Use `-Dfr.gpu=true` in the JVM options to try it. Remove the flag to turn it off. The experiment needs OpenGL 3.3 compatibility support. It uses the graphics driver directly and works independently of xCORE's optional CUDA calculations.

The windowed carrier test showed mixed results. See [benchmarks and reproduction steps](tools/benchmark/README.md) and [remaining checks](ROADMAP.md).

## Upstream installation and features

[Download upstream v1.1.1 for Windows and Linux](https://github.com/cyrrp/starsector-render/releases/tag/v1.1.1) · [Installation in English and Russian](INSTALL.txt) · [Changes](changelog.md)

This fork of [Genir's Fast Rendering](https://github.com/Halke1986/starsector-render) targets Starsector **0.98.5a-RC10**. The release ZIP contains both ready-to-use agents. Pick the folder for your operating system.

Already using Fast Rendering or Mikohime? Close the game, back up your FR files and replace the JAR referenced by your launcher's `-javaagent` option. Keep its filename and your launcher settings. On Windows also update `fr.version.txt`. Check the game log for `Fast Rendering: v1.1.1`.

For a new installation, use the [step-by-step instructions](INSTALL.txt). Fast Rendering runs beside the game JARs, outside the mods folder. See [Genir's compatibility notes](fr.readme.txt) for other mods.

Keep the GraphicsLib cache when upgrading. Changing the FR version can trigger a single DDS validation pass and a new AFAP snapshot.

## What changes during loading

- Genir's CSV parser reads standalone spreadsheets. If a quote is left open, the error shows the last complete row. Quote normalization preserves how Starsector handles consecutive typographic quotes.
- Graphics buffers are allocated in batches. The loading bar can draw while sprite uploads are queued. OpenAL buffer allocations run one at a time.
- Linux can read VRAM Optimizer's DDS cache metadata copied from Windows. The files on disk stay as they are.
- With [StarsectorPrepatcher 0.25.1](https://github.com/cyrrp/StarsectorPrepatcher/releases/tag/v0.25.1), cached GraphicsLib normal maps can stay compressed in video memory. Unused DDS sprites can remain unloaded during map validation.
- Optional GL30 mipmap generation can change fine details and memory usage. It is off by default. See [the options](INSTALL.txt) before enabling it.

When combining the agents, keep Fast Rendering first, [AFAP](https://github.com/cyrrp/AFAP) second and StarsectorPrepatcher last. An existing FR resource cache agent stays before Fast Rendering.

## Building the fork

Use a full Git clone on Linux with JDK 17, Bash, GNU coreutils, patch and Python 3. The build reads three files from the history of this repository. For the game classpath, pass the directory containing `starfarer.api.jar`, `fs.common_obf.jar`, `lwjgl.jar` and the other 0.98.5a-RC10 JARs.

```sh
git clone --branch main https://github.com/mordzerat/starsector-render.git
cd starsector-render
./build.sh /path/to/starsector-core
python3 release.py
```

The agents and ZIP are written to `out/`. To run the tests, place the Linux and Windows game JARs under `/path/to/inputs/linux` and `/path/to/inputs/starsector-core` respectively. Run `./test.sh /path/to/inputs`. Pass a StarsectorPrepatcher directory as the second argument to test both agents together.

Releases use `vMAJOR.MINOR.PATCH`, with `-rc.N` for release candidates. Increment the major version for incompatible changes, the minor version for compatible features and the patch version for fixes. Keep `fr.version.txt` and [Version.java](modules/renderer/src/com/genir/renderer/Version.java) in sync. Packaging checks both compiled agents against the text file.

Both agents include Genir’s changes through [3319e2d0](https://github.com/Halke1986/starsector-render/commit/3319e2d0fde7868aed57181a9f4595463a52b1c9). The Linux build uses the earlier [v1.0.10](https://github.com/Halke1986/starsector-render/tree/v1.0.10) versions of three GL classes and the portable loading bar change. [The build script](build.sh) compiles both variants from source and applies [the startup changes](tools/Overlay.java) to the compiled renderer. The game JARs and compilation stubs stay out of the release.

## Credits and licensing

Original mod by Genir. Fork maintained by cyrrp. Both use [the Unlicense](LICENSE). The embedded ASM libraries retain their [own license](ASM-LICENSE.txt).
