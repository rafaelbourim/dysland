import QtQuick
import QtQuick.Controls
import "IslandPalette.js" as P
TextField {
    id: c
    implicitHeight: 32
    color: enabled ? P.ink : P.disabled
    selectionColor: P.selected; selectedTextColor: P.ink
    font.family: luma.fontFamily; font.pixelSize: 13
    leftPadding: 10; rightPadding: 8
    background: Rectangle {
        color: P.field; radius: 10
        border.width: c.activeFocus ? 1 : 0; border.color: P.focus
    }
}

