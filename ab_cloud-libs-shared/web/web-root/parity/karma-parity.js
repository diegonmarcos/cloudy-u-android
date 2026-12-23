// #2216 G1/G3/G4 copied into the generated web root's karma.config.d by cloud-android-web-parity-run.py wasm (the parity job only): a page test renders
// the whole app at 1082 x 2402 px and posts its dump and pixels to the job's receiver, far longer than Mocha's and Karma's default limits.
config.set({ browserNoActivityTimeout: 900000, browserDisconnectTimeout: 900000, browserDisconnectTolerance: 0, captureTimeout: 300000, pingTimeout: 900000 });
config.client = config.client || {};
config.client.mocha = Object.assign(config.client.mocha || {}, { timeout: 900000 });
config.client.captureConsole = true;
