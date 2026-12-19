import QtQuick

Item {
    id: glass
    objectName: inset ? "" : "liquidModule"

    property real corner: 31
    property bool solid: true
    property bool reducedMotion: false
    property bool iconOnly: false
    property bool inset: false
    property bool hovered: false
    property bool pressed: false
    property real revealLight: 0
    property real tint: inset ? 0.12 : 0.046

    // The QML material softly covers the edge of KWin's integer-pixel mask.
    readonly property real blurInset: 0.75
    readonly property real r: Math.min(corner, width / 2, height / 2)
    readonly property bool renderGlass: GraphicsInfo.api !== GraphicsInfo.Software
    property real highlight: pressed ? 0.105 : hovered ? 0.055 : 0
    Behavior on highlight {
        NumberAnimation { duration: glass.reducedMotion ? 0 : 105; easing.type: Easing.OutCubic }
    }


    Rectangle {
        anchors.fill: parent
        radius: glass.r
        antialiasing: true
        color: glass.solid ? "#171d28" : Qt.rgba(.052,.068,.093,glass.tint)
        border.width: 1
        border.pixelAligned: false
        border.color: glass.pressed ? "#75eff5ff" : "#42edf4ff"
    }
}
