import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
Item {
    id: panel
    property var bridge
    property var shelf
    property string uiFont
    property bool reducedMotion: false
    signal backRequested()
    function acceptDrop(drop) {
        if (drop.hasUrls && drop.urls.length === 1 && bridge.sendFile(drop.urls[0]))
            drop.acceptProposedAction()
    }
    DropArea {
        anchors.fill: parent
        enabled: panel.visible && !!panel.bridge && !panel.bridge.busy
        onDropped: function(drop) { panel.acceptDrop(drop) }
    }
    ColumnLayout {
        anchors.fill: parent; anchors.margins: 10; spacing: 6
        RowLayout {
            Layout.fillWidth: true
            IslandActionButton {
                objectName: "islandReceiveUsb"
                symbol: "down"; label: "Receber do Galaxy"; enabled: !!panel.bridge && !panel.bridge.busy
                onClicked: panel.bridge.listen()
            }
            IslandActionButton {
                objectName: "islandSendUsbText"
                symbol: "send"; label: "Enviar texto ao Galaxy"; enabled: !!panel.bridge && !panel.bridge.busy && draft.text.trim().length>0
                onClicked: if (panel.bridge.sendText(draft.text)) draft.clear()
            }
            IslandActionButton { symbol: "stop"; label: "Cancelar transferência"; visible: !!panel.bridge && panel.bridge.busy && !panel.bridge.pending; onClicked: panel.bridge.cancel() }
        }
        Rectangle {
            Layout.fillWidth: true; Layout.preferredHeight: 52
            color: "#000000"; radius: 10; border.color: "#333333"
            Flickable {
                anchors.fill: parent; anchors.margins: 5; clip: true
                contentWidth: width; contentHeight: Math.max(height, draft.contentHeight)
                TextArea.flickable: TextArea {
                    id: draft; objectName: "islandUsbDraft"; padding: 5
                    color: "white"; placeholderText: "Texto"; placeholderTextColor: "#8b8b8b"
                    font.family: panel.uiFont; wrapMode: TextEdit.Wrap; textFormat: TextEdit.PlainText
                    background: null
                }
            }
        }
        Label {
            Layout.fillWidth: true; text: panel.bridge && panel.bridge.pending ? panel.bridge.pending : ""
            color: "white"; visible: text.length>0; elide: Text.ElideMiddle; textFormat: Text.PlainText
        }
        RowLayout {
            visible: !!panel.bridge && !!panel.bridge.pending
            IslandActionButton { objectName: "islandUsbAccept"; symbol: "check"; label: "Aceitar"; onClicked: panel.bridge.decide(true) }
            IslandActionButton { symbol: "close"; label: "Recusar"; onClicked: panel.bridge.decide(false) }
        }
        ColumnLayout {
            visible: !!panel.bridge && !!panel.bridge.preview && !panel.bridge.pending
            Layout.fillWidth: true
            Text {
                Layout.fillWidth: true; text: panel.bridge && panel.bridge.preview ? panel.bridge.preview : ""
                color: "white"; maximumLineCount: 2; elide: Text.ElideRight; wrapMode: Text.Wrap
                textFormat: Text.PlainText
            }
            RowLayout {
                IslandActionButton { symbol: "copy"; label: "Copiar texto"; onClicked: panel.bridge.copyText() }
                IslandActionButton { symbol: "close"; label: "Dispensar"; onClicked: panel.bridge.clearPreview() }
            }
        }
        ListView {
            Layout.fillWidth: true; Layout.fillHeight: true; Layout.minimumHeight: 20; clip: true
            visible: !panel.bridge || !panel.bridge.pending
            model: panel.shelf ? panel.shelf.rows : []
            header: Label { text: "Arraste um arquivo ou escolha da prateleira"; color: "#a7a7a7" }
            delegate: RowLayout {
                required property var modelData
                width: ListView.view.width
                Label { Layout.fillWidth: true; text: modelData.name; textFormat: Text.PlainText; elide: Text.ElideRight; color: "#efefef" }
                IslandActionButton {
                    symbol: "send"; label: "Enviar arquivo"
                    enabled: !!panel.bridge && !panel.bridge.busy && modelData.valid
                    onClicked: panel.bridge.sendReference(modelData.key)
                }
            }
        }
        Label {
            Layout.fillWidth: true; visible: text !== ""
            text: !panel.bridge ? "" : panel.bridge.progress>=0 ? panel.bridge.progress+"%" : panel.bridge.status
            color: "#b6b6b6"; textFormat: Text.PlainText; elide: Text.ElideMiddle
        }
    }
}