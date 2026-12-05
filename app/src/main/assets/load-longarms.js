// LongArms loader — loads liblongarms.so into the running game.
// The .so does the actual modding (hooks OVRPlugin hand poses).
// This .js is only the carrier: frida-inject runs it inside the game,
// it loads the .so, the .so installs its hooks ~15 s later.
// Frida 17 only. No static Module.* calls except Module.load.
//
// TEMPLATE: __PKG__ is replaced by longarms.sh with the game's package
// name before injecting. If you run this file by hand, the first path
// is wrong and it falls back to the second one.
(function () {
    var paths = [
        '/data/data/__PKG__/liblongarms.so',
        '/data/local/tmp/liblongarms.so'
    ];
    var loaded = null;
    for (var i = 0; i < paths.length; i++) {
        try {
            loaded = Module.load(paths[i]);
            console.log('[LongArms] OK loaded ' + paths[i] + ' base=' + loaded.base);
            break;
        } catch (e) {
            console.log('[LongArms] ' + paths[i] + ' failed: ' + e);
        }
    }
    if (!loaded) {
        console.log('[LongArms] FAILED to load from both paths — tell Flint the exact lines above.');
    } else {
        console.log('[LongArms] Long arms 2.0x ONLY — hooks install ~15 s after load. Watch logcat -s LONGARMS for ALL HOOKS INSTALLED.');
    }
})();
