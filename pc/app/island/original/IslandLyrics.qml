import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "IslandPalette.js" as P

Item {
    id: q
    objectName: "islandLyricsPanel"
    required property var source
    required property var media
    property bool reducedMotion: false
    readonly property var dataNow: source.snapshot
    readonly property var lines: dataNow.lines || []
    property double sampleAt: Date.now()
    property double clock: Date.now()
    onMediaChanged: { sampleAt=Date.now(); clock=sampleAt }
    readonly property real position: Number(media.position || 0) + (media.playing ? Math.min(1.5,Math.max(0,clock-sampleAt)/1000) : 0)
    readonly property int currentLine: lineAt(position)
    property int presentedLine: 0
    property int pendingLine: 0
    property int motionLine: 0
    property real lineOffset: 0
    property real lyricInk: 1
    property string lyricPhase: ""
    function settleLyrics() {
        lyricStep.stop()
        lyricDissolve.stop()
        presentedLine = Math.max(0,currentLine)
        pendingLine = presentedLine
        lineOffset = 0
        lyricInk = 1
        lyricPhase = ""
    }
    function routeLine() {
        pendingLine = Math.max(0,currentLine)
        if (reducedMotion || !visible || dataNow.state!=="synced") { settleLyrics(); return }
        if (lyricPhase || pendingLine===presentedLine) return
        motionLine = pendingLine
        if (Math.abs(motionLine-presentedLine)===1) {
            lyricPhase = "step"
            lyricStep.to = presentedLine-motionLine
            lyricStep.start()
        } else {
            lyricPhase = "out"
            lyricDissolve.to = 0
            lyricDissolve.start()
        }
    }
    onCurrentLineChanged: routeLine()
    onLinesChanged: settleLyrics()
    onVisibleChanged: if (!visible) settleLyrics(); else routeLine()
    onReducedMotionChanged: if (reducedMotion) settleLyrics()
    NumberAnimation {
        id: lyricStep; target:q; property:"lineOffset"; from:0; duration:225
        easing.type:Easing.InOutCubic
        onFinished: {
            q.presentedLine=q.motionLine
            q.lineOffset=0
            q.lyricPhase=""
            q.routeLine()
        }
    }
    NumberAnimation {
        id: lyricDissolve; target:q; property:"lyricInk"; duration:115
        easing.type:Easing.InOutSine
        onFinished: {
            if (q.lyricPhase==="out") {
                q.presentedLine=q.pendingLine
                q.lyricPhase="in"
                lyricDissolve.to=1
                lyricDissolve.start()
            } else {
                q.lyricPhase=""
                q.routeLine()
            }
        }
    }
    function lineAt(t) {
        if (dataNow.state !== "synced" || !lines.length) return -1
        let lo=0,hi=lines.length
        while(lo<hi) { const m=Math.floor((lo+hi)/2); if(lines[m].at<=t)lo=m+1;else hi=m }
        return lo-1
    }
    function phrase(i) { return i>=0 && i<lines.length ? lines[i].text || "♪" : "" }
    Timer { interval: 120; repeat: true; running: q.visible && q.dataNow.state==="synced" && q.media.playing; onTriggered:q.clock=Date.now() }
    ColumnLayout {
        anchors.fill: parent; spacing: 8
        RowLayout {
            Layout.fillWidth:true
            Text { text:"Letra";font.family:luma.fontFamily;font.pixelSize:14;font.weight:Font.DemiBold;color:P.ink;Layout.fillWidth:true }
            Text { text:"LRCLIB";visible:q.source.authorized;color:P.muted;font.family:luma.fontFamily;font.pixelSize:10 }
        }
        Item {
            id: lyricViewport
            Layout.fillWidth: true; Layout.fillHeight: true
            visible:q.dataNow.state==="synced"; clip:true
            readonly property real slotHeight: Math.max(37,Math.min(57,height*.30))
            Item {
                anchors.fill: parent
                opacity: q.lyricInk
                Repeater {
                    model: [-2,-1,0,1,2]
                    delegate: Text {
                        required property int modelData
                        readonly property real offset: modelData+q.lineOffset
                        readonly property real intensity: Math.max(0,1-Math.abs(offset))
                        width:lyricViewport.width
                        height:lyricViewport.slotHeight
                        y:(lyricViewport.height-height)/2+offset*height
                        text:q.phrase(q.presentedLine+modelData);textFormat:Text.PlainText
                        font.family:luma.fontFamily;font.pixelSize:18;font.weight:Font.DemiBold
                        elide:Text.ElideRight;maximumLineCount:2;wrapMode:Text.Wrap
                        verticalAlignment:Text.AlignVCenter
                        color:P.ink
                        opacity: Math.max(0,Math.min(1,(1.75-Math.abs(offset))*.8)) * (.54+.46*intensity)
                        scale:.95+.05*intensity
                        transformOrigin:Item.Left
                    }
                }
            }
        }
        ScrollView {
            Layout.fillWidth:true;Layout.fillHeight:true;visible:q.dataNow.state==="plain"
            contentWidth:availableWidth; clip:true
            Text { width:parent.width;text:q.dataNow.plain || "";textFormat:Text.PlainText;wrapMode:Text.Wrap;color:P.ink;font.family:luma.fontFamily;font.pixelSize:15 }
        }
        Text {
            Layout.fillWidth:true
            visible:q.dataNow.state!=="synced" && q.dataNow.state!=="plain"
            width:q.width;text:q.dataNow.message || "";wrapMode:Text.WordWrap;textFormat:Text.PlainText
            color:P.muted;font.family:luma.fontFamily;font.pixelSize:13
        }
        IslandPill {
            objectName:"allowLyricsLookup"
            text:"Buscar letras"
            visible:!q.source.authorized;onClicked:q.source.allow()
        }
        Item { Layout.fillHeight:true;visible:q.dataNow.state!=="synced" && q.dataNow.state!=="plain" }
    }
}

