import QtQuick
Canvas {
    id: icon
    property string kind: "wifi"
    property color ink: "#f4f6fa"
    property real level: 100
    property bool charging: false
    implicitWidth: 18; implicitHeight: 18
    onKindChanged: requestPaint()
    onInkChanged: requestPaint()
    onLevelChanged: requestPaint()
    onChargingChanged: requestPaint()
    onWidthChanged: requestPaint()
    onHeightChanged: requestPaint()
    onPaint: {
        const c = getContext("2d"); c.reset(); c.scale(width / 24, height / 24)
        c.strokeStyle = ink; c.fillStyle = ink; c.lineWidth = 1.8; c.lineCap = "round"; c.lineJoin = "round"
        function line(x,y,a,b) { c.beginPath(); c.moveTo(x,y); c.lineTo(a,b); c.stroke() }
        function circle(x,y,r,fill) { c.beginPath(); c.arc(x,y,r,0,2*Math.PI); fill ? c.fill() : c.stroke() }
        function roundRect(x,y,w,h,r) { c.beginPath(); c.roundedRect(x,y,w,h,r,r); c.stroke() }
        if (kind === "battery") {
            roundRect(2,6.4,18,11.2,2.4); line(22,10,22,14)
            c.fillRect(4.2,8.6,13.6*Math.max(0,Math.min(100,level))/100,6.8)
            if (charging) { c.strokeStyle = "#252b35"; c.lineWidth=1.5; c.beginPath(); c.moveTo(12,8);c.lineTo(9,12);c.lineTo(13,12);c.lineTo(11,16);c.stroke() }
        } else if (kind === "wired") {
            roundRect(5,3,14,11,2); line(12,14,12,20);line(5,20,19,20);circle(4,20,1,true);circle(20,20,1,true)
        } else if (kind === "wifi" || kind === "wifi-off") {
            c.lineWidth=2.3
            for (const r of [12,8,4]) { c.beginPath(); c.arc(12,18,r,Math.PI*1.22,Math.PI*1.78); c.stroke() }
            circle(12,18,1.45,true)
            if(kind === "wifi-off") { c.strokeStyle="#78818d"; c.lineWidth=4;line(4,3,20,21);c.strokeStyle=ink;c.lineWidth=1.7;line(4,3,20,21) }
        } else if (kind === "offline") {
            circle(12,12,8,false);line(6.5,6.5,17.5,17.5)
        } else if (kind === "media") {
            circle(12,12,8.6,false);c.beginPath();c.moveTo(10,7.5);c.lineTo(16,12);c.lineTo(10,16.5);c.closePath();c.fill()
        } else if (kind === "play") {
            c.beginPath();c.moveTo(7,4);c.lineTo(20,12);c.lineTo(7,20);c.closePath();c.fill()
        } else if (kind === "pause") {
            c.fillRect(6,4,4,16);c.fillRect(14,4,4,16)
        } else if (kind === "previous" || kind === "next") {
            if(kind === "previous") {c.translate(24,0);c.scale(-1,1)}
            c.beginPath();c.moveTo(4,5);c.lineTo(15,12);c.lineTo(4,19);c.closePath();c.fill();c.fillRect(17,5,2.5,14)
        } else if (kind === "overview") {
            roundRect(2.5,4,8,6,1);roundRect(13.5,4,8,6,1);roundRect(2.5,14,8,6,1);roundRect(13.5,14,8,6,1)
        }
    }
}
