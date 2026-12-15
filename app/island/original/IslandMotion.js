// A locally authored damped response inspired by the physical continuity of
// Apple's public demonstrations; these are not Apple's private timing values.
function settle(value) {
    var t = Math.max(0, Math.min(1, value));
    if (t === 0 || t === 1) return t;
    var a = 9, b = 7.5;
    function response(x) {
        return 1 - Math.exp(-a*x) * (Math.cos(b*x) + a/b*Math.sin(b*x));
    }
    return response(t) / response(1);
}

function content(value) {
    return Math.max(0, Math.min(1, (value - 0.38) / 0.62));
}

function mix(start, end, progress) {
    return start + (end - start) * progress;
}

function radius(travel) {
    return mix(22, 52, travel);
}

function revealDuration(from, to, files) {
    return Math.round((to === 1 ? (files ? 340 : 520) : (files ? 260 : 400))
                      * Math.abs(to - from));
}

function descent(progress) {
    const t = Math.max(0, Math.min(1, progress));
    return t * t * (3 - 2 * t);
}
