# Windowed carrier benchmark

## Results

Windows, Starsector 0.98.5a-RC10, Mikohime Java 28, xCORE 2.3.0 with adaptive CPU tuning and CUDA active, Core i7-8700 and RTX 3090. The only enabled mods were xCORE and the test mission. The game ran at 1600 × 900 in a window with sound disabled. xCORE selected eight combat threads in both runs.

| Combined DP | Condors | Wings | Original FPS | GPU FPS | Change | Original FR CPU ms/frame | GPU FR CPU ms/frame |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1,200 | 120 | 240 | 10.78 | 10.41 | −3.4% | 49.44 | 45.97 |
| 1,600 | 160 | 320 | 12.03 | 11.36 | −5.6% | 57.55 | 56.90 |
| 2,000 | 200 | 400 | 7.14 | 7.79 | +9.1% | 85.05 | 69.62 |

One run per build, original FR v1.1.1 first, GPU v1.2.0-rc.1 second. The GPU path reduced measured render-thread CPU time at all three sizes. Only the 2,000 DP stage also delivered higher mean FPS. At that size the 95th percentile frame duration fell from 276 to 235 ms. The worst frame still exceeded one second. [Full results](results.csv) include fighter counts, frame counts and timing outliers.

Treat this as an exploratory comparison. Each run is a continuous fight with reinforcements. Fighters die and respawn. The game limits the amount of simulated time per frame. A slower run can therefore reach a different point in the fight. The first stage includes xCORE tuning. Exact battle states differ between runs and the stages are unsuitable for estimating how performance scales with DP alone.

## Reproduce on Windows

Use PowerShell 7 with a full Java 28 JDK in `JAVA_HOME`. Set `$game` to the Starsector directory. The benchmark expects Mikohime with stock FR enabled and xCORE 2.3.0 installed. The Windows tests use a temporary hard link to the game JAR and need the same volume. The agent itself targets Java 17 bytecode like upstream.

```powershell
./tools/build-windows.ps1 -Core "$game/starsector-core"
./tools/test-windows.ps1 -Core "$game/starsector-core" -WithGL
./tools/benchmark/run.ps1 -Game $game -Run baseline
```

Open Missions, select **Carrier benchmark**, deploy the Condor and unpause. Keep the window visible. The test takes over the camera and closes its own game process after three stages. Then run the same mission with the fork.

```powershell
./tools/benchmark/run.ps1 -Game $game -Run gpu1 -Agent out/starsector-core/fr.jar -Options @('-Dfr.gpu=true','-Dfr.gpu.stats=true')
python tools/benchmark/report.py work/bench/baseline work/bench/gpu1
```

Use fresh names for repeated runs. Pass `-DP 2000` for a single size or `-DP '810,1200,1600,2000'` to include the 81-carrier case. The script prepares per-run paths under `work/bench` and copies xCORE there, including its saved performance profile. It skips AFAP and leaves the installed FR JAR unchanged.

Each side starts with a Condor. The plugin adds carriers to reach the requested combined deployment points. Each Condor costs 10 DP and carries two Broadsword wings of three fighters. Carrier hull damage is disabled to keep fleet counts stable. The camera shows 8,000 world units across, with the centre of the battle revealed. Each stage lasts 45 seconds of wall time. The report excludes its first 10 seconds. Frame intervals come from the combat plugin's advance callbacks. The meter samples main and FR render thread CPU time every 250 ms. CPU milliseconds per frame are estimated from sampled CPU utilisation and mean frame duration. They do not measure GPU execution time.

## Rendering scope

The vertex shader generates four corners per instance, applies rotation and translation, and retains fixed-function texture and colour handling. Particle data uses 13 floats per instance instead of expanding to four 16-float vertices on the CPU. Sprite batches require adjacent commands with the same texture, binding mode, wrap and blend factors. No draw reordering or texture repacking occurs. Unsupported hardware, incompatible states and small groups use the existing path. Tests cover overlapping sprites, colour, rotation, partial UVs, off-centre pivots, particles, state restoration and selected fallback cases.

| JVM option | Effect |
| --- | --- |
| `-Dfr.gpu=true` | Enable the experiment. Off by default. |
| `-Dfr.gpu.stats=true` | Print cumulative counts to standard output. |
| `-Dfr.gpu.minSprites=8` | Minimum consecutive sprite count. |
| `-Dfr.gpu.minParticles=64` | Minimum particle batch size. |
| `-Dfr.gpu.noSprites=true` | Keep original sprite draws. |
| `-Dfr.gpu.noParticles=true` | Keep original particle draws. |

The last periodic counter in the GPU run showed 125,536 sprite instances across 7,379 draws and 67,524,821 particle instances across 13,621 draws. These counters include menus and warm-up, and count the same objects again each frame. They do not identify why other draws stayed on the existing path.
