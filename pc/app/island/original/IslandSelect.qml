import QtQuick
import QtQuick.Controls
import "IslandPalette.js" as P
ComboBox {
    id: c
    implicitHeight: 32
    leftPadding: 12; rightPadding: 28
    hoverEnabled: true
    palette.base: P.popup; palette.text: P.ink
    palette.highlight: P.selected; palette.highlightedText: P.ink
    contentItem: Text {
        text: c.displayText; color: c.enabled ? P.ink : P.disabled
        font.family: luma.fontFamily; font.pixelSize: 12
        verticalAlignment: Text.AlignVCenter; elide: Text.ElideRight
    }
    indicator: ControlSymbol {
        x: c.width - width - 9; y: (c.height-height)/2
        name: "down"; width: 13; height: 13; ink: P.muted
    }
    background: Rectangle {
        radius: height/2
        color: c.down ? P.pressed : c.hovered ? P.hover : P.field
        border.width: c.visualFocus ? 1 : 0; border.color: P.focus
    }
    delegate: ItemDelegate {
        required property int index
        width: c.width; highlighted: c.highlightedIndex === index
        hoverEnabled: true
        contentItem: Text {
            text: c.textAt(index); color: P.ink; elide: Text.ElideRight
            verticalAlignment: Text.AlignVCenter
            font.family: luma.fontFamily; font.pixelSize: 12
        }
        background: Rectangle { radius: 9; color: parent.highlighted || parent.hovered ? P.selected : "transparent" }
    }
    popup: Popup {
        y: c.height + 4; width: c.width
        padding: 5
        implicitHeight: Math.min(152, list.contentHeight + 10)
        contentItem: ListView {
            id: list; clip: true
            implicitHeight: contentHeight
            model: c.popup.visible ? c.delegateModel : null
            currentIndex: c.highlightedIndex
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {}
        }
        background: Rectangle { radius: 14; color: P.popup; border.width: 1; border.color: P.divider }
    }
}

