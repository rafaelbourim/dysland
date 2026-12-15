import QtQuick
import "IslandPalette.js" as IslandPalette

Rectangle {
    objectName: "liquidModule"
    readonly property real corner: radius
    clip: true
    antialiasing: true
    border.width: 1
    border.color: IslandPalette.outline
    gradient: Gradient {
        GradientStop { position: 0; color: IslandPalette.surfaceTop }
        GradientStop { position: 1; color: IslandPalette.surfaceBottom }
    }
}
