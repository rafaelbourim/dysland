import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Popup {
    id: menu
    objectName: "windowsPopup"
    popupType: Popup.Window
    width: 294
    padding: 7
    margins: 8
    focus: true
    height: contentColumn.implicitHeight + topPadding + bottomPadding
    closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside
    enter: Transition { enabled: !menu.reducedMotion; NumberAnimation { property: "opacity"; from: 0; to: 1; duration: 100 } }
    exit: Transition { enabled: !menu.reducedMotion; NumberAnimation { property: "opacity"; to: 0; duration: 80 } }
    background: Rectangle { color: "#f32a303c"; radius: 14; border.width: 1; border.color: "#30ffffff" }

    required property var bridge
    property bool reducedMotion: false
    property string labelFont: "Sans Serif"
    property bool sessionAllowed: true
    property var selection: null
    property var windowRows: []
    property string message: ""
    onAboutToShow: {
        selection = null; message = ""
        windowRows = sessionAllowed ? bridge.openWindowMenu() : []
    }
    onClosed: {
        bridge.closeWindowMenu(); windowRows = []; selection = null
    }
    function choose(row) {
        selection = row
        Qt.callLater(function() { if(selectedHeader.visible) selectedHeader.forceActiveFocus(Qt.TabFocusReason) })
    }
    function act(direction) {
        const row=selection
        if (!row || !sessionAllowed) return
        if (bridge.windowAction(row.key, direction)) { close(); return }
        selection = null; windowRows = bridge.openWindowMenu()
        message = qsTr("A ação não foi aceita. A lista foi atualizada.")
    }

    component Choice: Button {
        id: b
        property bool centered: false
        property string suffix: ""
        implicitHeight: 32
        leftPadding: 9
        rightPadding: 9
        hoverEnabled: true
        font.family: menu.labelFont
        font.pixelSize: 13
        contentItem: RowLayout {
            spacing: 7
            Text {
                Layout.fillWidth: true
                text: b.text; textFormat: Text.PlainText; font: b.font; color: b.enabled ? "#f4f6fa" : "#aab2c1"
                verticalAlignment: Text.AlignVCenter
                horizontalAlignment: b.centered ? Text.AlignHCenter : Text.AlignLeft
                elide: Text.ElideRight
            }
            Text { visible: b.suffix !== ""; text: b.suffix; color: "#aab8cb"; font.pixelSize: 14 }
        }
        background: Rectangle {
            radius: 7
            color: b.down ? "#675778a8" : (b.hovered || b.visualFocus) ? "#405778a8" : "transparent"
        }
    }

    contentItem: ColumnLayout {
        id: contentColumn
        spacing: 3
        Label {
            Layout.fillWidth: true; visible: !menu.selection
            text: qsTr("Janelas abertas"); color: "#f4f6fa"; font.family: menu.labelFont; font.weight: Font.DemiBold
            leftPadding: 8; topPadding: 6; bottomPadding: 6
        }
        Rectangle { visible: !menu.selection; Layout.fillWidth: true; Layout.preferredHeight: 1; color: "#24ffffff" }
        Label {
            Layout.fillWidth: true; visible: !menu.selection && !menu.windowRows.length
            text: qsTr("Nenhuma janela disponível"); color: "#aab2c1"; leftPadding: 8; padding: 6
        }
        Label {
            Layout.fillWidth: true; visible: !menu.selection && menu.message !== ""
            text: menu.message; wrapMode: Text.Wrap; color: "#f9d6aa"; textFormat: Text.PlainText; padding: 6
        }
        ListView {
            id: rows; objectName: "topBarWindowRows"
            visible: !menu.selection && count > 0
            Layout.fillWidth: true
            Layout.preferredHeight: Math.min(240, count * 32)
            Layout.minimumHeight: 0
            model: menu.windowRows
            boundsBehavior: Flickable.StopAtBounds; clip: true
            ScrollBar.vertical: ScrollBar {}
            delegate: Choice {
                id: entry
                required property var modelData
                required property int index
                objectName: "topBarWindowRow-"+index
                height:32
                width: rows.width-8
                text: (modelData.active ? "✓  " : "")+modelData.label
                suffix: ">"
                Accessible.name: qsTr("Ações para ")+modelData.label
                onClicked: menu.choose(modelData)
                Keys.onPressed: function(event) {
                    const step=event.key===Qt.Key_Down?1:event.key===Qt.Key_Up?-1:0
                    const n=index+step
                    if(!step||n<0||n>=rows.count)return
                    rows.positionViewAtIndex(n,ListView.Contain)
                    Qt.callLater(function(){const item=rows.itemAtIndex(n);if(item)item.forceActiveFocus(Qt.TabFocusReason)})
                    event.accepted=true
                }
            }
        }
        Choice {
            id: selectedHeader; objectName: "topBarSelectedWindow"
            visible: !!menu.selection; Layout.fillWidth: true
            text: menu.selection ? menu.selection.label : ""
            suffix: "^"
            Accessible.name: qsTr("Voltar à lista de janelas")
            onClicked: menu.selection = null
        }
        GridLayout {
            objectName: "topBarWindowActions"
            visible: !!menu.selection && menu.selection.snap
            Layout.fillWidth: true
            columns: 2
            uniformCellWidths: true
            columnSpacing: 3; rowSpacing: 2
            Repeater {
                model: [{label:"Esquerda",id:"left"},{label:"Direita",id:"right"},{label:"Em cima",id:"top"},{label:"Embaixo",id:"bottom"}]
                delegate: Choice {
                    required property var modelData
                    objectName: "topBarSnap_"+modelData.id
                    Layout.fillWidth: true
                    text: modelData.label
                    centered: true
                    Accessible.name: qsTr("Encaixar na metade: ")+text
                    onClicked: menu.act(modelData.id)
                }
            }
        }
        Choice {
            objectName: "topBarRaiseWindow"
            visible: !!menu.selection
            Layout.fillWidth: true
            text: qsTr("Trazer para frente")
            onClicked: menu.act("focus")
        }
    }
}
