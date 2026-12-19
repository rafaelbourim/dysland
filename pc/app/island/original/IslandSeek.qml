import QtQuick
import QtQuick.Controls
import "IslandPalette.js" as P
Slider {
    id: c
    hoverEnabled: true
    leftPadding: 0; rightPadding: 0
    background: Rectangle {
        x: c.leftPadding; y: (c.height-height)/2
        width: c.availableWidth; height: 4; radius: 2; color: P.divider
        Rectangle { width: c.visualPosition*parent.width; height: parent.height; radius: 2; color: P.muted }
    }
    handle: Rectangle {
        x: c.leftPadding + c.visualPosition*Math.max(0,c.availableWidth-width)
        y: (c.height-height)/2; width: 11; height: 11; radius: 6
        color: P.ink
        border.width: c.visualFocus ? 2 : 0; border.color: P.focus
        opacity: c.hovered || c.pressed || c.visualFocus ? 1 : .64
    }
}

