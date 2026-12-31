# Fast Rendering GPU experiment

The Windows instancing and atlas [benchmarks](tools/benchmark/README.md) show mixed results. Keep both options off by default.

- [ ] Repeat the carrier runs in reversed order and compare frame times at a fixed simulation step.
- [x] Pack compatible textures at load time, reuse cached pages and measure texture changes within batches.
- [ ] Compare peak memory and load time with heavily modded fleets and DDS caches.
- [ ] Verify additional graphics drivers and mod shaders before considering a default change.
