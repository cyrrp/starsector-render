# Windowed carrier benchmark

For a normal game session, [xCORE's built-in carrier benchmark](https://github.com/mordzerat/xCORE#carrier-benchmark) runs 800, 1,200, 1,600 and 2,000 combined DP individually or in sequence. It pauses at the results and keeps the game open. The developer harness below runs in a separate profile and exits automatically. Pass `-DP '800,1200,1600,2000'` for the same four sizes. Its default remains the three stages measured here.

## Combat preview with the hardware HUD

Windows, Starsector 0.98.5a-RC10, Mikohime Java 28, i7-8700, RTX 3090, 1600 × 900 window. Both runs used FR v1.2.0-rc.3, the xCORE combat preview with adaptive CPU and CUDA, LunaLib 2.1.0, LazyLib 3.0 and the benchmark mission. The bottom-right HUD displayed 12 logical processors, GPU and VRAM. All three atlas pages were warm.

| Combined DP | ULTRA FPS | PERFORMANCE FPS | p95 ms ULTRA / PERFORMANCE | Worst ms ULTRA / PERFORMANCE | Frames over 200 ms ULTRA / PERFORMANCE |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1,200 | 12.35 | 13.18 | 135 / 119 | 257 / 210 | 1 / 1 |
| 1,600 | 7.88 | 13.67 | 454 / 99 | 792 / 162 | 36 / 0 |
| 2,000 | 5.59 | 12.17 | 576 / 101 | 1,287 / 155 | 37 / 0 |

One live run per preset. Both started large battles at 12 threads. PERFORMANCE kept 12 and ULTRA chose 6 after the first tuning window. ULTRA had periods of low CPU time on both main and render threads during the longest stalls. The samples cannot identify what they were waiting for. Different AI budgets, fighter counts and battle progress prevent attributing the gap to presets alone. The last PERFORMANCE motion sample recorded movement for all 200 carriers and 1,011 surviving tracked fighters. The separate paused combat sample measured 19.75 FPS for five seconds with PERFORMANCE. The ULTRA pause sample timed out.

At 2,000 DP PERFORMANCE used about 74.5 ms of main-thread and 65.3 ms of FR render-thread CPU time per frame. The threads overlap. Each exceeds the 38.5 ms budget for 26 FPS. GPU execution time was not measured.

These runs predate opt-in CPU culling, lifetime-stable particle and debris selection and smoother fighter glow transitions. The PERFORMANCE run also predates the separate campaign and combat counter switches. The [raw summaries](results.csv) use the run names `finalPerformance` and `finalUltra`.

## Earlier renderer comparison

Windows, Starsector 0.98.5a-RC10, Mikohime Java 28, xCORE 2.3.0 with adaptive CPU tuning and CUDA active, Core i7-8700 and RTX 3090. The only enabled mods were xCORE and the test mission. The game ran at 1600 × 900 in a window with sound disabled.

| Combined DP | Condors | Wings | Original FPS | Instancing FPS | Atlas + instancing FPS | Atlas vs original | Original → atlas p95 frame time |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1,200 | 120 | 240 | 10.78 | 10.41 | 11.08 | +2.8% | 200 → 187 ms |
| 1,600 | 160 | 320 | 12.03 | 11.36 | 11.48 | −4.6% | 135 → 131 ms |
| 2,000 | 200 | 400 | 7.14 | 7.79 | 7.44 | +4.2% | 276 → 276 ms |

One run per build in order. FR v1.1.1 (`baseline`) and v1.2.0-rc.1 (`gpu1`) both settled at eight combat threads. The cold-cache v1.2.0-rc.2 run (`atlas1`) settled at twelve. At 2,000 DP the FR render thread used 85.05, 69.62 and 73.05 CPU milliseconds per frame respectively. All three builds showed stalls longer than a second. Keep both features optional. [Full results](results.csv) include fighter counts, frame counts and timing outliers.

Treat this as an exploratory comparison. Each run is a continuous fight with reinforcements. Fighters die and respawn. The game limits the amount of simulated time per frame. A slower run can therefore reach a different point in the fight. The first stage includes xCORE tuning. Exact battle states differ between runs and the stages are unsuitable for estimating how performance scales with DP alone.

## Thread count and stalls

The same atlas build also ran twice with a warm cache. One test changed the starting thread count in an isolated copy of xCORE. The other used the existing **All available** setting and Java Flight Recorder. These two runs are diagnostics and have different CPU settings from the renderer comparison.

| xCORE combat mode | 1,200 DP FPS | 1,600 DP FPS | 2,000 DP FPS | Worst measured frame |
| --- | ---: | ---: | ---: | ---: |
| Adaptive, 6 → 12 (`atlas1`) | 11.08 | 11.48 | 7.44 | 1,355 ms |
| Adaptive, 12 → 8 (`atlasFull`) | 10.36 | 12.27 | 7.58 | 1,185 ms |
| All available, 12 (`atlasMax`) | 12.76 | 12.37 | 9.89 | 285 ms |

The first 299 intervals averaged 16.3 FPS starting at six and 16.4 starting at twelve. Across all four adaptive runs, the intervals at indices 332, 1382 and 1412 exceeded one second. These coincide with the predicted single-thread probes in xCORE's tuning schedule, assuming one eligible pass per frame. Starting higher leaves those probes in place. Fixed twelve avoided the long stalls here, but 29 of its 30 measured frames over 200 ms still landed at index 2 modulo 30, counting from zero across all stages including warm-up.

In that fixed-thread recording, 43% of xCORE AI worker samples on the recurring frames included `AttackAIModule` compared with 16% on other frames. The main thread spent much of the fight updating the simulation and preparing draw calls. The sample distribution points to attack AI as a profiling target. It cannot establish a single cause for the remaining stalls.

## What reaching 26 FPS would require

The frame budget at 26 FPS is 38.46 ms. The two threads overlap. Each must fit the budget, and waits or imbalanced work can raise frame times further.

| Combined DP | Main CPU ms/frame | FR CPU ms/frame | Minimum reduction on main / FR |
| ---: | ---: | ---: | ---: |
| 1,200 | 68.41 | 50.73 | 44% / 24% |
| 1,600 | 71.57 | 58.65 | 46% / 34% |
| 2,000 | 90.05 | 73.65 | 57% / 48% |

At 1,200 DP, 44% of the main thread's post-warm-up execution and native samples were in simulation outside ship AI, 24% in the AI pass and 25% in combat rendering. Remaining simulation work included entity removal and ship updates. FR still spent time submitting individual draws from the vertex interceptor and the regular sprite path. The recording sampled CPU activity only. Measuring time on the GPU requires a separate experiment.

## Reproduce on Windows

Use PowerShell 7 with a full Java 28 JDK in `JAVA_HOME`. Set `$game` to the Starsector directory. The benchmark expects Mikohime with stock FR enabled and xCORE 2.3.0 installed. The Windows tests use a temporary hard link to the game JAR and need the same volume. The agent itself targets Java 17 bytecode like upstream.

```powershell
./tools/build-windows.ps1 -Core "$game/starsector-core"
./tools/test-windows.ps1 -Core "$game/starsector-core" -WithGL
./tools/benchmark/run.ps1 -Game $game -Run baseline
```

Open Missions, select **Carrier benchmark**, deploy the Condor and unpause. Keep the window visible. The test takes over the camera and closes its own game process after three stages. Then run the same mission with the fork.

```powershell
$options = @('-Dfr.gpu=true','-Dfr.gpu.stats=true','-Dfr.atlas=true')
./tools/benchmark/run.ps1 -Game $game -Run atlas1 -Agent out/starsector-core/fr.jar -Options $options
python tools/benchmark/report.py work/bench/baseline work/bench/atlas1
```

For the preset comparison, set `$xcore` to the built xCORE preview folder. Install LunaLib and LazyLib. Run the mission once per command and wait for each game to close. The test copies the mods into isolated profiles. It excludes pauses and the command map from live samples.

```powershell
$cache = (Join-Path $PWD 'work/bench/atlas-cache').Replace('\','/')
$options = @('-Dfr.gpu=true','-Dfr.gpu.stats=true','-Dfr.atlas=true','-Dfr.hud=true','-Dfr.bench.pause=true', ('"-Dfr.atlas.cache=' + $cache + '"'))
./tools/benchmark/run.ps1 -Game $game -Run finalPerformance -Agent out/starsector-core/fr.jar -XCore $xcore -Preset PERFORMANCE -Options $options
./tools/benchmark/run.ps1 -Game $game -Run finalUltra -Agent out/starsector-core/fr.jar -XCore $xcore -Preset ULTRA -Options $options
python tools/benchmark/report.py work/bench/finalPerformance work/bench/finalUltra
```

Use fresh names for repeated runs. Pass `-DP 2000` for a single size or `-DP '810,1200,1600,2000'` to include the 81-carrier case. Add `-Dxcore.threads=0` to the options to fix the combat thread count at all available processors. To reproduce the modified starting count, the isolated test set the initial `chosen` value in xCORE 2.3.0's `Tuner` constructor to `processors` and kept the rest of the tuning schedule intact. The script prepares per-run paths under `work/bench` and copies xCORE there, including its saved performance profile. It skips AFAP and leaves the installed FR JAR unchanged.

Each side starts with a Condor. The plugin adds carriers to reach the requested combined deployment points. Each Condor costs 10 DP and carries two Broadsword wings of three fighters. Carrier hull damage is disabled to keep fleet counts stable. The camera shows 8,000 world units across, with the centre of the battle revealed. Each stage lasts 45 seconds of wall time. The report excludes its first 10 seconds. Frame intervals come from the combat plugin's advance callbacks. The meter samples main and FR render thread CPU time every 250 ms. CPU milliseconds per frame are estimated from sampled CPU utilisation and mean frame duration. They do not measure GPU execution time.

## Edge coverage

The Windows OpenGL test compares ordinary draws with instanced atlas draws and CPU clipping enabled. Ten rotating sprites cross all four viewport edges over 81 frames, including off-centre pivots. On the RTX 3090 all frames matched reference coverage, with 120,805 lit pixel samples and 320 of 810 instances rejected before upload. This synthetic check does not measure combat performance or cover every mod shader.

## Rendering scope

The vertex shader generates four corners per instance and applies rotation and translation. Particle data uses 13 floats per instance instead of expanding to four 16-float vertices on the CPU. Instancing alone requires adjacent sprites with the same texture and compatible state. The atlas also accepts adjacent compatible sprites from different textures across layers without reordering. Unsupported hardware, incompatible states and small groups use the existing path. Tests cover multiple layers, changed textures, overlapping sprites, colour, rotation, partial UVs, off-centre pivots, particles, state restoration and selected fallback cases.

| JVM option | Effect |
| --- | --- |
| `-Dfr.gpu=true` | Enable the experiment. Off by default. |
| `-Dfr.atlas=true` | Use a cached texture array with instancing. See [atlas settings](../../README.md#atlas-settings). |
| `-Dfr.gpu.stats=true` | Print cumulative counts to standard output. |
| `-Dfr.gpu.minSprites=4` | Minimum consecutive sprite count for single-texture instancing. |
| `-Dfr.gpu.minParticles=16` | Minimum particle batch size. |
| `-Dfr.gpu.cull=true` | Skip fully off-screen instances before upload. Disabled by default. |
| `-Dfr.gpu.noSprites=true` | Keep original sprite draws. |
| `-Dfr.gpu.noParticles=true` | Keep original particle draws. |

The atlas held 936 textures in 922 distinct slots on three 4096 × 4096 pages. All three pages loaded from cache on the next run. The last periodic atlas counter recorded 1,963,270 sprite instances across 202,470 draws spanning 963,200 texture changes, plus 71,382,293 particle instances across 13,530 draws. These counters include menus and warm-up and count the same objects again each frame.
