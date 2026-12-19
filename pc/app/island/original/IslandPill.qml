import QtQuick
import QtQuick.Controls
import "IslandPalette.js" as P
Button {
    id: c
    implicitHeight: 32
    leftPadding: 12; rightPadding: 12
    hoverEnabled: true
    contentItem: Text {
        text: c.text; color: c.enabled ? P.ink : P.disabled
        font.family: luma.fontFamily; font.pixelSize: 12
        verticalAlignment: Text.AlignVCenter; horizontalAlignment: Text.AlignHCenter
        elide: Text.ElideRight
    }
    background: Rectangle {
        radius: height/2
        color: c.down ? P.pressed : c.hovered ? P.hover : P.field
        border.width: c.visualFocus ? 1 : 0
        border.color: P.focus
    }
}

