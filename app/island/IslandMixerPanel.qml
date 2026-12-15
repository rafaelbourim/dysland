import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "."
import "original"
import "original/IslandPalette.js" as P

Rectangle {
    id: panel
    required property var mixer
    required property string family
    signal back()
    color: "transparent"; radius: 0
    objectName: "islandAudioMixerPanel"
    onVisibleChanged: mixer.setOpen(visible)
    Keys.onEscapePressed: back()
    MouseArea { anchors.fill: parent }
    ColumnLayout {
        anchors.fill: parent; anchors.margins: 0; spacing: 8
        RowLayout {
            Layout.fillWidth: true
            Label {
                Layout.fillWidth: true; text: "Volume por aplicativo"; color: "#f4f4f7"
                font.family: panel.family; font.pixelSize: 15; font.weight: Font.DemiBold
            }
            IslandPill {
                id: done
                objectName: "islandCloseAudioMixer"
                text: "Voltar"; Accessible.name: "Voltar para mídia"
                onClicked: panel.back()
            }
        }
        RowLayout {
            Layout.fillWidth: true
            IslandSelect {
                objectName: "islandMixerOutputPicker"
                Layout.fillWidth: true
                Layout.minimumWidth: 20
                Accessible.name: "Sa\u00edda mostrada no mixer"
                textRole: "label"
                model: {
                    const rows = [{label:"Sa\u00edda padr\u00e3o", token:0}]
                    for (const o of panel.mixer.outputs)
                        rows.push({label:o.name + (o.defaultOutput ? " (padr\u00e3o)" : ""),token:o.token})
                    return rows
                }
                currentIndex: {
                    const i = panel.mixer.outputs.findIndex(o => o.selected)
                    return i < 0 ? 0 : i + 1
                }
                onActivated: function(i) {
                    if (model[i]) panel.mixer.selectOutput(model[i].token)
                }
            }
            IslandPill {
                objectName: "islandMixerOpenWindowsSettings"
                visible: panel.mixer.hasWindowsSettings
                text: "Ajustes do Windows"
                Accessible.name: "Abrir mixer do Windows para alterar o roteamento"
                onClicked: panel.mixer.openWindowsMixer()
            }
        }
        Label {
            text: panel.mixer.status || (panel.mixer.rows.length === 0
                  ? panel.mixer.busy ? "Lendo a saída de áudio…" : "Nenhum aplicativo nesta saída."
                  : "O filtro n\u00e3o troca a sa\u00edda do Windows.")
            color: "#cacbd0"; wrapMode: Text.WordWrap; Layout.fillWidth: true
        }
        ScrollView {
            Layout.fillWidth: true; Layout.fillHeight: true
            contentWidth: availableWidth
            Column {
                width: parent.width
                spacing: 8
                Repeater {
                    model: panel.mixer.rows
                    delegate: ColumnLayout {
                        id: row
                        required property var modelData
                        width: parent.width
                        spacing: 1
                        Label {
                            text: row.modelData.name; color: "#f4f4f7"; textFormat: Text.PlainText
                            elide: Text.ElideRight; Layout.fillWidth: true
                            font.family: panel.family
                        }
                        RowLayout {
                            Layout.fillWidth: true
                            IslandSeek {
                                id: level
                                objectName: "islandMixerVolume"
                                Layout.fillWidth: true
                                from: 0; to: 1; stepSize: .05; snapMode: Slider.NoSnap
                                enabled: panel.mixer.writable
                                Accessible.name: "Volume de " + row.modelData.name
                                property int dragToken: 0
                                property bool changedDuringPress: false
                                Component.onCompleted: value = row.modelData.volume
                                Connections {
                                    target: panel.mixer
                                    function onRowsChanged() { if (!level.pressed) level.value = row.modelData.volume }
                                }
                                onPressedChanged: {
                                    if (pressed) {
                                        dragToken = row.modelData.token
                                        changedDuringPress = false
                                    } else if (changedDuringPress) {
                                        changedDuringPress = false
                                        if (!panel.mixer.setVolume(dragToken, value)) value = row.modelData.volume
                                    }
                                }
                                onMoved: {
                                    if (pressed) changedDuringPress = true
                                    else if (!panel.mixer.setVolume(row.modelData.token, value)) value = row.modelData.volume
                                }
                            }
                            IslandPill {
                                objectName: "islandMixerMute"
                                text: row.modelData.muted ? "Reativar som" : "Silenciar"
                                Accessible.name: text + " de " + row.modelData.name
                                enabled: panel.mixer.writable && !panel.mixer.busy
                                onClicked: panel.mixer.setMuted(row.modelData.token, !row.modelData.muted)
                            }
                        }
                    }
                }
            }
        }
    }
    function focusClose() { done.forceActiveFocus() }
}
