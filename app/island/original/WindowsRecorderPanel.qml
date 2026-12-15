import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
Item {
    id: panel
    property var recorder: null
    property bool discardConfirm: false
    objectName: "islandWindowsRecorder"
    ColumnLayout {
        anchors.fill: parent; anchors.margins: 16; spacing: 12
        Label { text: "Gravador local"; color: "#eef2f7"; font.pixelSize: 17 }
        Label {
            text: "Ensaio de bancada, sem acesso ao microfone."
            color: "#bdc4ce"; Layout.fillWidth: true; wrapMode: Text.WordWrap
        }
        Label {
            text: panel.recorder ? (panel.recorder.running ? "Gravando sinal sint\u00e9tico" :
                                    panel.recorder.state === "paused" ? "Pausado" :
                                    panel.recorder.state === "saved" ? "WAV salvo" : panel.recorder.status) : ""
            color: "#eff0f3"; Layout.fillWidth: true
        }
        Label {
            objectName: "recorderDuration"
            text: (panel.recorder ? Number(panel.recorder.captured).toFixed(1) : "0") + " s"
            color: "#edf3f6"; font.pixelSize: 24
        }
        RowLayout {
            Button {
                objectName: "recorderPrimary"
                enabled: !!panel.recorder && !panel.discardConfirm
                text: !panel.recorder || !panel.recorder.active ? "Iniciar ensaio" : (panel.recorder.running ? "Pausar" : "Retomar")
                onClicked: panel.recorder.running ? panel.recorder.pause() : panel.recorder.active ? panel.recorder.resume() : panel.recorder.start()
            }
            Button {
                objectName: "recorderFinish"
                visible: !!panel.recorder && panel.recorder.active
                enabled: !panel.discardConfirm
                text: "Finalizar e salvar"; onClicked: panel.recorder.finish()
            }
            Button {
                objectName: "recorderRequestDiscard"
                visible: !!panel.recorder && panel.recorder.active && !panel.discardConfirm
                text: "Descartar"
                onClicked: { if (panel.recorder.running) panel.recorder.pause(); panel.discardConfirm = true }
            }
        }
        RowLayout {
            visible: panel.discardConfirm
            Button { objectName: "recorderKeep"; text: "Manter trecho"; onClicked: panel.discardConfirm = false }
            Button {
                objectName: "recorderConfirmDiscard"
                text: "Confirmar descarte"
                onClicked: if (panel.recorder.discard()) panel.discardConfirm = false
            }
        }
        Item { Layout.fillHeight: true }
    }
}
