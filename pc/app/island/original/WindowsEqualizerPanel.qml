import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "IslandPalette.js" as P
Item {
    id: panel
    objectName: "islandWindowsEqualizer"
    required property var source
    ColumnLayout {
        anchors.fill: parent; anchors.margins: 8; spacing: 7
        Label {
            text: "Cinco bandas e perfis por sa\u00edda de \u00e1udio."
            wrapMode: Text.WordWrap; Layout.fillWidth: true; color: "#bdc9d2"
        }
        RowLayout {
            Layout.fillWidth: true
            IslandSelect {
                objectName: "eqOutputSelect"
                Layout.fillWidth: true; Layout.minimumWidth: 1
                Accessible.name: "Sa\u00edda para o perfil"
                model: panel.source.outputs; textRole: "name"; currentIndex: panel.source.selectedIndex
                onActivated: function(i) { panel.source.select(i) }
            }
            IslandSelect {
                objectName: "eqPresetSelect"
                Layout.fillWidth: true; Layout.minimumWidth: 1
                Accessible.name: "Perfil"
                model: panel.source.presets; currentIndex: panel.source.presets.indexOf(panel.source.activePreset)
                enabled: panel.source.selectedIndex >= 0
                onActivated: function(i) { panel.source.setPreset(textAt(i)) }
            }
        }
        RowLayout {
            Label { text: "Ganho pr\u00e9vio (dB)"; color: "#ecf2f6" }
            IslandField {
                objectName: "eqPreamp"
                Accessible.name: "Ganho pr\u00e9vio em decib\u00e9is"
                Layout.preferredWidth: 70
                text: String(panel.source.config.preamp)
                enabled: panel.source.selectedIndex >= 0
                onEditingFinished: if (!panel.source.setPreamp(Number(text.trim().replace(",",".")))) text=String(panel.source.config.preamp)
            }
            Switch {
                id: bypassSwitch
                text: "Sem equalização"; checked: panel.source.config.bypass
                enabled: panel.source.selectedIndex >= 0
                spacing: 9; leftPadding: 2; rightPadding: 2
                indicator: Rectangle {
                    x: bypassSwitch.leftPadding
                    y: (bypassSwitch.height-height)/2
                    width: 34; height: 19; radius: 10
                    color: bypassSwitch.checked ? "#485c74" : P.selected
                    border.width: bypassSwitch.visualFocus ? 1 : 0; border.color: P.focus
                    Rectangle {
                        x: bypassSwitch.checked ? parent.width-width-3 : 3
                        y: 3; width: 13; height: 13; radius: 7; color: P.ink
                        Behavior on x { enabled: !luma.reducedMotion; NumberAnimation { duration: 140 } }
                    }
                }
                contentItem: Text {
                    leftPadding: 44
                    text: bypassSwitch.text; color: bypassSwitch.enabled ? P.ink : P.disabled
                    font.family: luma.fontFamily; font.pixelSize: 12; verticalAlignment: Text.AlignVCenter
                }
                onClicked: panel.source.setBypass(checked)
            }
        }
        Label { text: "Banda      Frequ\u00eancia (Hz) / Q / Ganho (dB)"; color: "#b4bfcd" }
        Repeater {
            model: panel.source.config.bands
            delegate: RowLayout {
                required property int index
                required property var modelData
                id: band
                Layout.fillWidth: true
                Label { text: String(band.index+1); color: "#edf3fa"; Layout.preferredWidth: 35 }
                Repeater {
                    model: band.modelData
                    delegate: IslandField {
                        required property int index
                        required property var modelData
                        Layout.fillWidth: true; Layout.minimumWidth: 1
                        Layout.preferredWidth: 84

                        text: String(modelData)
                        Accessible.name: [ "Frequ\u00eancia", "Q", "Ganho" ][index] + " banda " + String(band.index+1)
                        enabled: panel.source.selectedIndex >= 0
                        onEditingFinished: if (!panel.source.setBand(band.index,index,Number(text.trim().replace(",",".")))) text=String(modelData)
                    }
                }
            }
        }
        Label { text: panel.source.status; wrapMode: Text.WordWrap; Layout.fillWidth: true; color: "#bac7d2" }
        Item { Layout.fillHeight: true }
    }
}
