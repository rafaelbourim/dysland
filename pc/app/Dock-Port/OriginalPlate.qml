import QtQuick
import "../rbglass" as RB

Item {
    id: root
    property bool liquid: false
    property bool lightAppearance: false
    property bool reducedMotion: false
    readonly property bool rbReady: backdrop.validBackdrop && GraphicsInfo.api !== GraphicsInfo.Software
    // Stable sample area: the glass grows on hover, not the captured region.
    Item {
        id: captureArea
        x: (root.width - width) / 2
        width: Math.max(root.width, root.parent ? root.parent.width : root.width)
        height: root.height
    }
    RB.BackdropLayer { id: backdrop; targetItem: captureArea; softness: 2.0 }
    RB.RBLiquidGlass {
        anchors.fill: parent
        visible: root.rbReady
        opacity: root.rbReady ? 1 : 0
        Behavior on opacity {
            enabled: !root.reducedMotion
            NumberAnimation { duration: 150; easing.type: Easing.OutCubic }
        }
        source: backdrop.texture
        stageWidth: backdrop.sampleWidth
        stageHeight: backdrop.sampleHeight
        sampleX: -captureArea.x - backdrop.originX
        sampleY: -backdrop.originY
        corner: Math.min(24,root.height/2)
        strength: .56
    }
    Rectangle {
        anchors.fill: parent
        radius: Math.min(24,root.height/2)
        antialiasing: true
        objectName: "dockPlateFill"
        // The coating and rim must never jump with backdrop eligibility.
        color: root.lightAppearance ? "#51eef2f7" : "#68151924"
        border.width: 1
        border.color: root.lightAppearance ? "#b8ffffff" : "#33dfe9ff"
    }
}
