import QtQuick
import "../rbglass" as RB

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
    property var backdropLayer: null
    property Item backdropTarget: null
    readonly property bool rbReady: backdropLayer && backdropTarget && backdropLayer.validBackdrop &&
                                    GraphicsInfo.api !== GraphicsInfo.Software
    readonly property point localSample: {
        if (!backdropTarget) return Qt.point(0,0)
        const trackLayout = x + y + width + height + (parent ? parent.x+parent.y : 0)
        return mapToItem(backdropTarget,0,0)
    }

    property real tint: inset ? 0.12 : 0.046

    // The QML material softly covers the edge of KWin's integer-pixel mask.
    readonly property real blurInset: 0.75
    readonly property real r: Math.min(corner, width / 2, height / 2)
    readonly property bool renderGlass: GraphicsInfo.api !== GraphicsInfo.Software
    property real highlight: pressed ? 0.105 : hovered ? 0.055 : 0
    Behavior on highlight {
        NumberAnimation { duration: glass.reducedMotion ? 0 : 105; easing.type: Easing.OutCubic }
    }

    RB.RBLiquidGlass {
        anchors.fill: parent
        visible: glass.rbReady
        source: glass.backdropLayer ? glass.backdropLayer.texture : null
        stageWidth: glass.backdropLayer ? glass.backdropLayer.sampleWidth : 1
        stageHeight: glass.backdropLayer ? glass.backdropLayer.sampleHeight : 1
        sampleX: glass.backdropLayer ? glass.localSample.x-glass.backdropLayer.originX : 0
        sampleY: glass.backdropLayer ? glass.localSample.y-glass.backdropLayer.originY : 0
        corner: glass.r
        strength: glass.pressed ? .65 : glass.hovered ? .60 : .55
    }

    Rectangle {
        anchors.fill: parent
        visible: true
        radius: glass.r
        antialiasing: true
        color: glass.rbReady ? Qt.rgba(.045,.056,.08,.22+glass.highlight) : Qt.rgba(.045,.056,.08,glass.solid ? .70 : .22)
        border.width: 1
        border.pixelAligned: false
        border.color: glass.pressed ? "#75eff5ff" : "#42edf4ff"
    }
}

