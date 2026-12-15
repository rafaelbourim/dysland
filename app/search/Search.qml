import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "../island/original"
import "../island/original/IslandPalette.js" as Palette
import "../island/original/IslandMotion.js" as Motion

FocusScope {
    id: root
    readonly property int desiredHeight: 70 + (query.text.trim().length ? Math.max(1, Math.min(6, finder.rows.length)) * 46 + 22 : 0)
    property real reveal: 1
    function reset() {
        query.clear()
        list.currentIndex = -1
        query.forceActiveFocus()
        reveal = 0
        animate.start()
    }
    NumberAnimation {
        id: animate
        target: root
        property: "reveal"
        from: 0
        to: 1
        duration: finder.reduced ? 0 : Motion.revealDuration(0, 1, false)
    }
    Shortcut { sequence: "Escape"; onActivated: finder.dismiss() }

    IslandSurface {
        anchors.fill: parent
        radius: 26
        opacity: Motion.content(root.reveal)
        scale: Motion.mix(.96,1,Motion.settle(root.reveal))
        FontLoader { id: inter; source: "../topbar/assets/InterVariable.ttf" }
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 14
            spacing: 6
            RowLayout {
                Layout.fillWidth: true
                Image {
                    Layout.preferredWidth: 28
                    Layout.preferredHeight: 28
                    source: "../Dock-Port/assets/search-original.svg"
                    fillMode: Image.PreserveAspectFit
                }
                TextField {
                    id: query
                    objectName: "lumaSearchQuery"
                    Layout.fillWidth: true
                    Layout.preferredHeight: 40
                    font.family: inter.name
                    font.pixelSize: 19
                    color: Palette.ink
                    placeholderText: "Buscar aplicativos"
                    placeholderTextColor: Palette.muted
                    Accessible.name: placeholderText
                    background: Item {}
                    selectByMouse: true
                    maximumLength: 100
                    onTextChanged: {
                        finder.query(text)
                        list.currentIndex = finder.rows.length ? 0 : -1
                    }
                    Keys.onDownPressed: if (finder.rows.length) list.currentIndex = Math.min(list.currentIndex + 1, finder.rows.length - 1)
                    Keys.onUpPressed: if (finder.rows.length) list.currentIndex = Math.max(0, list.currentIndex - 1)
                    onAccepted: if (list.currentIndex >= 0 && list.currentIndex < finder.rows.length) finder.openResult(finder.rows[list.currentIndex].id)
                }
            }
            Label {
                visible: query.text.trim().length > 0 && finder.rows.length === 0
                Layout.fillWidth: true
                Layout.fillHeight: true
                leftPadding: 7
                verticalAlignment: Text.AlignVCenter
                color: Palette.muted
                font.family: inter.name
                text: finder.status
            }
            ListView {
                id: list
                objectName: "lumaSearchResults"
                visible: query.text.trim().length > 0 && count > 0
                Layout.fillWidth: true; Layout.fillHeight: true
                clip: true
                model: finder.rows
                boundsBehavior: Flickable.StopAtBounds
                onCountChanged: if (currentIndex < 0 && count > 0) currentIndex = 0
                delegate: ItemDelegate {
                    id: result
                    required property int index
                    required property var modelData
                    width: ListView.view.width
                    height: 44
                    highlighted: ListView.isCurrentItem
                    text: modelData.title
                    Accessible.name: text
                    leftPadding: 11
                    background: Rectangle { radius: 11; color: result.highlighted ? Palette.selected : result.hovered ? Palette.hover : "transparent" }
                    contentItem: Text {
                        text: result.text
                        textFormat: Text.PlainText
                        elide: Text.ElideRight; color: Palette.ink
                        font.family: inter.name; font.pixelSize: 15
                        verticalAlignment: Text.AlignVCenter
                    }
                    onClicked: finder.openResult(modelData.id)
                }
            }
        }
    }
}
