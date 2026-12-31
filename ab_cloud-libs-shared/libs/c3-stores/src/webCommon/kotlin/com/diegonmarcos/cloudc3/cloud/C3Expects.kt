package com.diegonmarcos.cloudc3.cloud

// #2503 the web build's half of the platform seams: its common compilation cannot name a plain function of src/wasmJsMain, so it needs the
// declaration. Outside src/commonMain because the Android library (not multiplatform) compiles that directory and declares plain functions.
expect fun platformDataSource(): C3DataSource

expect fun platformHttp(): C3HttpEngine
