# Fast Rendering for Starsector · GPU experiment

This experimental fork starts from [cyrrp's v1.1.1](https://github.com/cyrrp/starsector-render/tree/v1.1.1) of Genir's Fast Rendering. It adds optional OpenGL instancing, dynamic sprite atlases and a persistent atlas cache. The original drawing path remains the default. The Windows build logs `v1.2.0-rc.6` and the compact game label displays `FR2.0-rc.6`.

Use `-Dfr.gpu=true -Dfr.atlas=true` in the JVM options to try all three features. Omit the second option for instancing alone. Remove both to return to the original renderer. The experiment needs OpenGL 3.3 compatibility support. It works independently of xCORE's optional OpenCL calculations and requires no Prepatcher.

## Tested versions

**FR 1.2.0-rc.6** is a standalone experimental fork of [cyrrp's FR 1.1.1](https://github.com/cyrrp/starsector-render/releases/tag/v1.1.1) for Starsector **0.98.5a-RC10**. Install one FR agent. This release moves the hardware display on the title screen clear of mod buttons in the top left corner. Like rc.5, it batches engine flames, checks cosmetic effects before the game creates them and can switch to PERFORMANCE in slow battles. Flame batching is on by default. The other changes only act when a visual preset or the automatic switch is enabled.

The Windows agent passed the headless and OpenGL tests with Java 28. Releases no longer include a Linux agent. The last one tested was rc.4, under WSLg. Fullscreen rendering remains unverified. The earlier Windows carrier benchmark used a 1600 × 900 window and an RTX 3090. Use windowed mode on this setup to avoid missing ships.

| Optional component | Role in testing |
| --- | --- |
| [Mikohime 1.1.0](https://github.com/GaiusCassiusL/Starsector_Mikohime-Unofficial-Java28-Configurator/releases/tag/v1.1.0) and [Temurin 28+29 EA](https://github.com/adoptium/temurin28-binaries/releases/tag/jdk-28%2B29-ea-beta) | Windows launcher and JVM. FR still targets Java 17 bytecode. |
| [xCORE 2.9.0-rc.1](https://github.com/mordzerat/xCORE) | Combat CPU work and optional integration with the settings menu, including the automatic PERFORMANCE switch. xCORE requires Java 28. FR rendering uses OpenGL independently of xCORE's OpenCL calculations. |
| [LunaLib 2.1.0](https://github.com/Lukas22041/LunaLib/releases/tag/2.1.0) and [LazyLib 3.0](https://github.com/LazyWizard/lazylib/releases/tag/3.0) | With xCORE, configure the presets and HUD in **Mod Settings → xCORE**. Without these mods use the JVM options below. |
| [VRAM Optimizer 1.0.51](https://github.com/DeCEll-1/VramOptimizer/releases/tag/v1.0.51), [PatchLib 1.1.2](https://github.com/Lukas22041/PatchLib/releases/tag/1.1.2) and [GraphicsLib 1.12.4](https://fractalsoftworks.com/forum/index.php?topic=10982.0) | Present in the [37-mod startup check](https://github.com/mordzerat/xCORE/blob/main/docs/MODS.md). The [carrier runs](tools/benchmark/README.md) used a smaller test profile. |

[AFAP 0.5.1](https://github.com/cyrrp/AFAP/releases/tag/v0.5.1) caches startup separately from the FR atlas. Keep its agent after FR. FR plans pages during loading and waits until the first normal frame to upload the texture array. This keeps the array out of AFAP's startup snapshot. Leave sound enabled for snapshot capture.

The 37-mod test captured and restored an AFAP snapshot. A restored startup can bypass FR's texture loader. The atlas reported 365 textures after a regular startup and only two at the restored title screen. Other textures keep their ordinary rendering path. For consistent atlas benchmarks use the [isolated test profile](tools/benchmark/README.md), which omits AFAP.

With instancing, `-Dfr.gpu.cull=true` optionally skips fully off-screen instances before upload. The test accounts for rotation and off-centre pivots, keeps edge intersections and falls back to the shader for perspective. It leaves texture coordinates and draw order intact. It is off by default. Its performance impact in combat is unmeasured.

Engine flames are recorded once per ship and drawn in one batch per texture. They use additive blending, so grouping them leaves the picture unchanged. This works with or without instancing and is on by default. Add `-Dfr.flames=false` to return to the game's own flame drawing.

## Atlas settings

FR packs eligible uncompressed ship, weapon, missile, debris and effect textures as they load. It keeps the original textures available for incompatible draws. Consecutive sprites with compatible rendering state can share a draw across array layers. Particle groups can sample the same array. Draw order stays intact. Compressed DDS textures retain their existing lazy loading and sampling path.

| JVM option | Default | Purpose |
| --- | --- | --- |
| `-Dfr.atlas.pageSize=4096` | 4096 | Square page size, rounded down to a power of two between 64 and 4096. |
| `-Dfr.atlas.mib=256` | 256 | Additional GPU storage budget in MiB. Zero disables atlas allocation. |
| `-Dfr.atlas.minSprites=3` | 3 | Minimum run of compatible, ordered sprites. |
| `-Dfr.atlas.cache=off` | Enabled | Disable disk caching, or supply a cache directory instead of `off`. |

The default texture array reserves three RGBA8 layers with four mip levels each, totalling 255 MiB of additional GPU storage. FR also keeps a bounded copy of eligible source pixels in memory for later layout changes. Oversized textures and overflow use the original path. Each tile has a padded border and independent mipmaps to limit bleeding.

The local cache lives in `.cache/starsector-fr/atlas-v2` under the user's home directory. It contains layout metadata and processed texture pixels. Keep it local. FR fingerprints image contents, dimensions and sampling settings, reuses matching placements and rebuilds changed or damaged pages. Clearing the cache while the game is closed forces a rebuild. A warm cache still requires decoding source images and uploading to GPU memory.

The windowed carrier test showed mixed results. See [benchmarks and reproduction steps](tools/benchmark/README.md) and [remaining checks](ROADMAP.md). For an in-game comparison, the optional [xCORE carrier benchmark](https://github.com/mordzerat/xCORE#carrier-benchmark) offers 800, 1,200, 1,600 and 2,000 DP.

## Combat visuals

FR runs independently. No other mod is required for the visual presets, the HUD or the renderer. Choose a JVM option below. Without an explicit preset, the optional xCORE LunaLib menu can select a preset on save. Otherwise the default is ULTRA.

| Option | Combat detail |
| --- | --- |
| `-Dfr.detail=ULTRA` | Keep all effects. |
| `-Dfr.detail=PERFORMANCE` | Target 26 FPS. At maximum reduction, draw 10% of cosmetic particles, stop new engine trails, simplify small additive effects on distant fighters and skip cosmetic debris. Most effects left out are never created. |
| `-Dfr.detail=CUSTOM` | Set `-Dfr.targetFps=26`, `-Dfr.minParticles=50`, `-Dfr.fighterDetail=true` and `-Dfr.reduceDebris=true` as desired. |

Add `-Dfr.detail.auto=12,16` to use PERFORMANCE in battles that stay below 12 FPS and return to your preset above 16. xCORE's menu turns this on by default. A preset set with `-Dfr.detail` needs the option above.

The frame rate target controls visual detail only. FR adjusts the share of new cosmetic particles and debris as frame time crosses the target. Each particle keeps its first visibility choice until it expires. Small additive fighter effects fade across at least eight frames. Pausing holds the current level. Hulls, hit particles, HUD elements and simulation updates stay active.

## Optional performance display on Windows

Add `-Dfr.hud=true` to extend the game's FPS and idle counter in its Insignia font. The display shows system-wide usage for each logical processor, NVIDIA GPU 0 and its video memory. It works independently of atlas and instancing settings. The original counter must be visible. Remove the option to disable the display.

The extended counter sits at the bottom right in combat. On the title screen it starts a quarter of the way across the top. It hides during campaign play by default. Standalone switches are `-Dfr.hud.campaign=true` and `-Dfr.hud.combat=false`. The optional xCORE Interface tab can change both settings and the hardware readout live.

Two background readers start when the hardware display first renders. They use the system copies of `typeperf.exe` and `nvidia-smi.exe` at one-second intervals and stop on normal game exit. The CPU reader requires Windows performance counters with English names. Unavailable counters show `--`. The readings include other programs.

## Windows preview installation

For an existing Windows FR installation, close the game and back up the agent JAR and version file. Replace the JAR named by your launcher's `-javaagent` option with `Windows/fr.jar`, keeping the original filename. Update `fr.version.txt` from the same folder. Keep the existing launcher settings and verify `Fast Rendering: v1.2.0-rc.6` in the game log. No xCORE installation is needed.

## Full installation

[Download FR 1.2.0-rc.6](https://github.com/mordzerat/starsector-render/releases/tag/v1.2.0-rc.6) · [Installation in English and Russian](INSTALL.txt) · [Changes](changelog.md)

This fork of [Genir's Fast Rendering](https://github.com/Halke1986/starsector-render) targets Starsector **0.98.5a-RC10**. Download `FastRendering-v1.2.0-rc.6.zip` from the release assets. The package contains the Windows agent and launcher.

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

On Windows, use PowerShell 7, a JDK and the installed game's `starsector-core` directory. The preview was built with JDK 28. Set `JAVA_HOME` to that JDK and `STARSECTOR_HOME` to the game directory.

```powershell
./tools/build-windows.ps1 -Core "$env:STARSECTOR_HOME/starsector-core"
```

The Windows agent is `out/starsector-core/fr.jar`. Use it with `fr.version.txt` from the repository root for the [preview installation](#windows-preview-installation). A GitHub source ZIP does not contain a compiled FR agent.

Use a full Git clone on Linux with JDK 17, Bash, GNU coreutils, patch and Python 3. The Linux build reads earlier versions of `GL32.java` and `VertexInterceptor.java` from Git history. Both agents use the current `Context.java` to release GPU resources before closing the display. For the game classpath, pass the directory containing `starfarer.api.jar`, `fs.common_obf.jar`, `lwjgl.jar` and the other 0.98.5a-RC10 JARs.

```sh
git clone --branch main https://github.com/mordzerat/starsector-render.git
cd starsector-render
./build.sh /path/to/starsector-core
```

The agents are written to `out/`. `python release.py` packages the Windows agent as a release ZIP. To run the tests, place the Linux and Windows game JARs under `/path/to/inputs/linux` and `/path/to/inputs/starsector-core` respectively. Run `./test.sh /path/to/inputs`. Pass a StarsectorPrepatcher directory as the second argument to test both agents together.

Releases use `vMAJOR.MINOR.PATCH`, with `-rc.N` for release candidates. Increment the major version for incompatible changes, the minor version for compatible features and the patch version for fixes. Keep `fr.version.txt` and [Version.java](modules/renderer/src/com/genir/renderer/Version.java) in sync. Packaging checks the compiled agent against the text file.

Both agents include Genir’s changes through [3319e2d0](https://github.com/Halke1986/starsector-render/commit/3319e2d0fde7868aed57181a9f4595463a52b1c9). The Linux build uses the portable [v1.0.10](https://github.com/Halke1986/starsector-render/tree/v1.0.10) GL changes and loading bar patch while retaining the new batching methods. [The build script](build.sh) compiles both variants from source and applies [the startup changes](tools/Overlay.java) to the compiled renderer. The game JARs and compilation stubs stay out of the release.

## Credits and licensing

Original mod by Genir. This experimental fork by mordzerat builds on cyrrp's v1.1.1. The code uses [the Unlicense](LICENSE). The embedded ASM libraries retain their [own license](ASM-LICENSE.txt).
