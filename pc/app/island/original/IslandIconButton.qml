import QtQuick
import QtQuick.Controls
import "IslandPalette.js" as IslandPalette

Button {
    id: control
    property string symbol: "controls"
    property string label: ""
    property color activeInk: IslandPalette.accent
    property color accentInk: "transparent"
    property bool reducedMotion: luma.reducedMotion
    implicitWidth: 34
    implicitHeight: 34
    padding: 0
    Accessible.name: label
    ToolTip.visible: hovered && label.length > 0
    ToolTip.delay: 500
    ToolTip.text: label

    // Animate the ink and plate; the input rectangle must never shrink under a press.
    property real visualPressScale: down && !reducedMotion ? 0.94 : 1
    Behavior on visualPressScale {
        enabled: !control.reducedMotion
        NumberAnimation { duration: 150; easing.type: Easing.OutCubic }
    }
    background: Rectangle {
        scale: control.visualPressScale
        radius: Math.min(width, height) / 2
        color: control.down ? IslandPalette.pressed : control.highlighted ? IslandPalette.selected
              : control.hovered ? IslandPalette.hover : "transparent"
        Behavior on color { enabled: !control.reducedMotion; ColorAnimation { duration: 125 } }
        border.width: control.visualFocus ? 1 : 0
        border.color: IslandPalette.focus
    }
    contentItem: Item {
        scale: control.visualPressScale
        ControlSymbol {
            anchors.centerIn: parent
            width: 17
            height: 17
            name: control.symbol
            ink: !control.enabled ? IslandPalette.disabled
                 : control.accentInk.a > 0 ? control.accentInk
                 : control.highlighted ? control.activeInk : IslandPalette.ink
        }
    }
}
