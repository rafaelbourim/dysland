import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
Item {
    id: panel
    property var source: null
    property string uiFont
    property bool reducedMotion
    property bool interactive: true
    property bool choosingFile: false
    signal fileChosen(string key)
    signal backRequested()
    signal dismissRequested()
    FileDialog {
        id: pick
        title: "Adicionar refer\u00eancias locais"
        fileMode: FileDialog.OpenFiles
        onAccepted: if (source) source.addReferences(selectedFiles)
    }
    DropArea {
        anchors.fill: parent
        enabled: panel.interactive && panel.visible && !panel.choosingFile
        onDropped: function(drop) { if(drop.hasUrls && source) source.addReferences(drop.urls) }
    }
    ColumnLayout {
        anchors.fill: parent; anchors.margins: 10; spacing: 8
        RowLayout {
            Layout.fillWidth: true
            Label {
                Layout.fillWidth: true; color: "#f0f2f5"; font.family: panel.uiFont
                text: panel.choosingFile ? "Vincular arquivo" : "Prateleira de arquivos"
                elide: Text.ElideRight
            }
            Button {
                text: "Adicionar"; visible: !panel.choosingFile; enabled: !!panel.source
                onClicked: pick.open()
            }
            Button { text: "Voltar"; onClicked: panel.backRequested() }
        }
        Label {
            Layout.fillWidth: true; color: "#b0bbc8"; wrapMode: Text.WordWrap
            text: source && source.status ? source.status :
                panel.choosingFile ? "Escolha uma refer\u00eancia da prateleira." :
                "Arraste arquivos para guardar um atalho. Os originais ficam onde est\u00e3o."
        }
        ListView {
            Layout.fillWidth: true; Layout.fillHeight: true; clip: true; spacing: 5
            model: panel.source ? panel.source.rows : []
            delegate: RowLayout {
                required property var modelData
                width: ListView.view.width
                Label { Layout.fillWidth: true; text: modelData.name; textFormat: Text.PlainText; elide: Text.ElideRight; color: "#e0e6ec" }
                Button {
                    text: panel.choosingFile ? "Vincular" : "Abrir"
                    enabled: modelData.valid && modelData.canOpen
                    onClicked: panel.choosingFile ? panel.fileChosen(modelData.key) : panel.source.openReference(modelData.key)
                }
                Button { text: "Remover"; visible: !panel.choosingFile; onClicked: panel.source.removeReference(modelData.key) }
            }
        }
    }
}
