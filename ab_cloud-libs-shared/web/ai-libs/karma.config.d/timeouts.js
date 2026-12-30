// #2490 the terminal emulator tests block the page for seconds at a time (thousands of inputs, each checked over the whole history): give the
// runner longer than its 2 s reconnect default before it gives up on the browser.
config.set({
    browserDisconnectTimeout: 30000,
    browserNoActivityTimeout: 120000,
    pingTimeout: 30000,
});
config.client = config.client || {};
config.client.mocha = Object.assign({}, config.client.mocha, { timeout: 60000 });
