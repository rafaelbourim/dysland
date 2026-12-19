import QtQuick

// The face is drawn natively: no image frames, network, or desktop tracking.
Item {
    id: face
    width: 56; height: 26
    property bool awake: true
    property bool busy: false
    property bool listening: false
    property bool reducedMotion: false
    property bool hovered: false
    property real gaze: 0
    property real lid: 1
    property int glance: 0
    readonly property color eyeColor: listening ? "#97e0d0" : busy ? "#b8c4ff" : "#e6e0ff"
    readonly property int glancePause: [3800, 1700, 3300, 1700][glance % 4]

    Row {
        anchors.centerIn: parent; spacing: 11
        transform: [
            Translate { x: face.gaze; y: face.hovered ? -1 : -Math.abs(face.gaze) * 0.10 },
            Rotation { origin.x: 15.5; origin.y: 11.5; angle: face.gaze * 0.25 }
        ]
        Repeater {
            model: 2
            Item {
                required property int index
                width: 10; height: 23
                Rectangle {
                    anchors.centerIn: parent; width: 10
                    height: Math.max(2, (face.hovered ? 21 : 18) * face.lid)
                    radius: width / 2; color: face.eyeColor
                    antialiasing: true
                    Behavior on height { enabled: !blink.running && !face.reducedMotion; NumberAnimation { duration: 160 } }
                    Rectangle { anchors.top: parent.top; anchors.topMargin: 2; anchors.horizontalCenter: parent.horizontalCenter; width: 4; height: Math.min(5,parent.height-2); radius: 2; color: "#60ffffff"; visible: parent.height > 8 }
                }
            }
        }
    }
    Behavior on gaze { enabled: !face.reducedMotion; NumberAnimation { duration: 700; easing.type: Easing.InOutSine } }
    Timer {
        interval: face.glancePause; repeat: true
        running: face.awake && !face.reducedMotion
        onTriggered: {
            face.glance = (face.glance + 1) % 4
            face.gaze = [0, 8, 0, -8][face.glance]
            if (face.glance % 2 === 0) blink.restart()
        }
    }
    SequentialAnimation {
        id: blink
        NumberAnimation { target: face; property: "lid"; to: 0.1; duration: 85; easing.type: Easing.InSine }
        PauseAnimation { duration: 35 }
        NumberAnimation { target: face; property: "lid"; to: 1; duration: 140; easing.type: Easing.OutCubic }
    }
    onAwakeChanged: if (!awake) { blink.stop(); lid = 1; gaze = 0 }
    onReducedMotionChanged: if (reducedMotion) { blink.stop(); lid = 1; gaze = 0 }
}
