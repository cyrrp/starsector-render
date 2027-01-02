# Fast Rendering GPU experiment

The Windows instancing and atlas [benchmarks](tools/benchmark/README.md) show mixed results. Keep both options off by default.

- [ ] Repeat the carrier runs in reversed order and compare frame times at a fixed simulation step.
- [x] Pack compatible textures at load time, reuse cached pages and measure texture changes within batches.
- [x] Verify rotating sprites across all four viewport edges with pre-upload culling enabled.
- [x] Measure ULTRA and PERFORMANCE at 1,200, 1,600 and 2,000 DP with the hardware HUD.
- [ ] Repeat those presets at a fixed thread count with the latest particle and glow changes. Compare pre-upload culling on and off.
- [ ] Compare peak memory and load time with heavily modded fleets and DDS caches.
- [ ] Verify additional graphics drivers and mod shaders before considering a default change.
