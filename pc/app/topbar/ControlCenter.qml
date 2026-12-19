import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "CentralTokens.js" as Tokens
import "../rbglass" as RB

ColumnLayout {
    id: panel
    required property var bridge
    required property string labelFont
    property var mediaBridge: null
    property var media: mediaBridge ? mediaBridge.snapshot : ({})
    property bool reducedMotion: false
    property int section: 0
    signal requestedClose()
    spacing: Tokens.gap

    property Item captureArea: panel
    Component { id: glassSourceComponent; RB.BackdropLayer { targetItem: panel.captureArea; softness: 7.0 } }
    property var glassSource: null
    Component.onCompleted: glassSource = glassSourceComponent.createObject(panel.parent || panel, {visible: true, z: -10})
    component Copy: Label {
        font.family: panel.labelFont
        font.pixelSize: 14
        color: Tokens.ink
        elide: Text.ElideRight
        Layout.fillWidth: true
    }
    component Caption: Copy { font.pixelSize: 12; color: Tokens.secondary }
    component Glass: LinuxControlMaterial {
        reducedMotion: panel.reducedMotion
        solid: true
        backdropLayer: panel.glassSource
        backdropTarget: panel
    }
    component Capsule: Button {
        id: cap
        property string symbol: "controls"
        property string detail: ""
        property bool active: false
        property bool roundOnly: false
        implicitHeight: 64
        implicitWidth: roundOnly ? 64 : 150
        Layout.minimumWidth: 0
        Layout.fillWidth: true
        hoverEnabled: true
        Accessible.name: text + (detail ? ", " + detail : "")
        background: Glass {
            corner: Math.min(width,height)/2
            iconOnly: cap.roundOnly
            hovered: cap.hovered
            pressed: cap.down
            Rectangle {
                anchors.fill: parent; anchors.margins: 2
                radius: parent.r
                visible: cap.visualFocus
                color: "transparent"
                border.width: 2; border.color: Tokens.focus
            }
        }
        contentItem: Item {
            Rectangle {
                id: badge
                width: cap.roundOnly ? parent.width : 42
                height: cap.roundOnly ? parent.height : 42
                x: cap.roundOnly ? 0 : 4
                radius: Math.min(width,height)/2
                anchors.verticalCenter: parent.verticalCenter
                color: cap.active ? "#fcffffff" : cap.roundOnly ? "transparent" : "#25ffffff"
                LinuxControlSymbol {
                    anchors.centerIn: parent
                    width: cap.roundOnly ? 26 : 23; height: width
                    name: cap.symbol; ink: cap.active ? Tokens.accent : Tokens.lightInk
                }
            }
            ColumnLayout {
                visible: !cap.roundOnly
                anchors.left: badge.right; anchors.leftMargin: 8
                anchors.right: parent.right; anchors.rightMargin: 4
                anchors.verticalCenter: parent.verticalCenter
                spacing: 2
                Copy { text: cap.text; font.weight: Font.DemiBold; minimumPixelSize: 12; fontSizeMode: Text.HorizontalFit }
                Caption { text: cap.detail; minimumPixelSize: 11; fontSizeMode: Text.HorizontalFit }
            }
        }
        ToolTip.visible: hovered && !!text
        ToolTip.text: Accessible.name
    }
    component Small: Button {
        id: small
        property string symbol: "controls"
        implicitWidth: 30; implicitHeight: 30
        hoverEnabled: true
        background: Rectangle {
            radius: height/2
            color: small.down ? "#38ffffff" : small.hovered ? "#20ffffff" : "transparent"
            border.width: small.visualFocus ? 1.5 : 0; border.color: Tokens.focus
        }
        contentItem: Item {
            LinuxControlSymbol {
                anchors.centerIn: parent
                width: 19; height: 19
                name: small.symbol; ink: Tokens.lightInk
                opacity: small.enabled ? 1 : .4
            }
        }
        ToolTip.visible: hovered && !!Accessible.name
        ToolTip.text: Accessible.name
    }
    component Module: Item {
        id: box
        default property alias cards: body.data
        property real corner: 31
        Layout.fillWidth: true
        implicitHeight: body.implicitHeight + 24
        Glass { anchors.fill: parent; corner: box.corner }
        ColumnLayout { id: body; anchors.fill: parent; anchors.margins: 12; spacing: 5 }
    }

    RowLayout {
        visible: panel.section !== 0
        Layout.fillWidth: true
        Small { symbol: "back"; Accessible.name: "Voltar aos controles"; onClicked: panel.section=0 }
        Copy { text: panel.section === 1 ? "Rede" : panel.section === 2 ? "Bluetooth" : "Ajustes"; font.pixelSize: 17; font.weight: Font.DemiBold }
        Small { symbol: "close"; Accessible.name: "Fechar central"; onClicked: panel.requestedClose() }
    }
    RowLayout {
        visible: panel.section === 0
        Layout.fillWidth: true
        spacing: Tokens.gap
        ColumnLayout {
            Layout.fillWidth: true; Layout.preferredWidth: 1; Layout.minimumWidth: 0
            spacing: Tokens.gap
            Capsule {
                objectName: "controlCenterNetworkSettings"
                symbol: panel.bridge.networkKind === "wifi" ? "wifi" : "network"
                text: "Rede"; detail: panel.bridge.networkLabel
                active: panel.bridge.networkKind !== "offline"
                onClicked: panel.section=1
            }
            Capsule {
                objectName: "controlCenterBluetoothSettings"
                symbol: "bluetooth"; text: "Bluetooth"; detail: "Consultar"
                onClicked: panel.section=2
            }
            Capsule { symbol: "sharing"; text: "Compartilhar"; detail: "Não migrado"; enabled: false }
        }
        ColumnLayout {
            Layout.fillWidth: true; Layout.preferredWidth: 1; Layout.minimumWidth: 0
            spacing: Tokens.gap
            Module {
                Layout.preferredHeight: 138
                corner: 33
                Rectangle {
                    width: 38; height: 38; radius: 9
                    color: "#25dce7f5"
                    LinuxControlSymbol { anchors.centerIn: parent; width: 22; height: 22; name: "music" }
                }
                Copy { text: panel.media.title || "Não reproduzindo"; font.pixelSize: 12; font.weight: Font.DemiBold }
                Caption { text: panel.media.artist || ""; visible: !!text }
                Item { Layout.fillHeight: true }
                RowLayout {
                    Layout.fillWidth: true; spacing: 0
                    Small { Layout.fillWidth: true; symbol: "previous"; Accessible.name: "Faixa anterior"; enabled: panel.bridge.actionsAllowed && !!panel.media.canPrevious; onClicked: panel.mediaBridge.command("previous") }
                    Small { Layout.fillWidth: true; symbol: panel.media.playing ? "pause" : "play"; Accessible.name: panel.media.playing ? "Pausar" : "Reproduzir"; enabled: panel.bridge.actionsAllowed && !!panel.media.canPlayPause; onClicked: panel.mediaBridge.command("play_pause") }
                    Small { Layout.fillWidth: true; symbol: "next"; Accessible.name: "Próxima faixa"; enabled: panel.bridge.actionsAllowed && !!panel.media.canNext; onClicked: panel.mediaBridge.command("next") }
                }
            }
            RowLayout {
                Layout.fillWidth: true; spacing: Tokens.gap
                Capsule { roundOnly: true; symbol: "windows"; text: "Monitores · Ajustes do Windows"; enabled: panel.bridge.actionsAllowed; onClicked: {if(panel.bridge.displaySettings())panel.requestedClose()} }
                Capsule { roundOnly: true; symbol: "music"; text: "Som · Ajustes do Windows"; enabled: panel.bridge.actionsAllowed; onClicked: {if(panel.bridge.soundSettings())panel.requestedClose()} }
            }
        }
    }
    RowLayout {
        visible: panel.section === 0
        Layout.fillWidth: true; spacing: Tokens.gap
        Capsule { symbol: "dark"; text: "Aparência"; detail: "Não migrada"; enabled: false }
        Capsule { symbol: "moon"; text: "Foco"; detail: "Não migrado"; enabled: false }
    }
    Module {
        visible: panel.section === 0
        RowLayout {
            Layout.fillWidth: true
            Copy { text: "Tela"; font.weight: Font.DemiBold }
            Small {
                objectName: "controlCenterDisplaySettings"
                symbol: "display"; Accessible.name: "Abrir ajustes de tela do Windows"
                enabled: panel.bridge.actionsAllowed
                onClicked: {if(panel.bridge.displaySettings())panel.requestedClose()}
            }
        }
        Caption { objectName: "controlCenterDisplay"; text: panel.bridge.displayMode; visible: !!text }
        Caption { text: "Brilho e luz noturna nos Ajustes do Windows"; wrapMode: Text.WordWrap }
    }
    Module {
        visible: panel.section === 0
        RowLayout {
            Layout.fillWidth: true
            Copy { objectName: "controlCenterAudio"; text: "Som"; font.weight: Font.DemiBold }
            Caption { Layout.fillWidth: false; text: panel.bridge.volumeLevel < 0 ? "Indisponível" : (panel.bridge.volumeMuted ? "Silenciado" : panel.bridge.volumeLevel + "%") }
        }
        RowLayout {
            Layout.fillWidth: true; spacing: 8
            LinuxControlSymbol { Layout.preferredWidth: 22; Layout.preferredHeight: 22; name: panel.bridge.volumeMuted ? "mute" : "audio" }
            ProgressBar {
                id: meter; objectName: "controlCenterVolumeMeter"
                Layout.fillWidth: true; from: 0; to: 100
                value: Math.max(0,panel.bridge.volumeLevel)
                Accessible.name: "Volume da saída · somente leitura"
                background: Rectangle { implicitHeight: 12; radius: 6; color: "#35d8e6f5" }
                contentItem: Item {
                    implicitHeight: 12
                    Rectangle { height: parent.height; width: meter.visualPosition*parent.width; radius: 6; color: "#e7f2ff" }
                }
            }
            Small {
                objectName: "controlCenterSoundSettings"
                symbol: "controls"; Accessible.name: "Abrir ajustes de som do Windows"
                enabled: panel.bridge.actionsAllowed
                onClicked: {if(panel.bridge.soundSettings())panel.requestedClose()}
            }
        }
    }
    Module {
        visible: panel.section === 1 || panel.section === 2
        Caption { text: panel.section === 1 ? panel.bridge.networkLabel : "Consulte e gerencie os dispositivos nos Ajustes do Windows."; wrapMode: Text.WordWrap }
        Button {
            Layout.fillWidth: true; enabled: panel.bridge.actionsAllowed
            text: panel.section === 1 ? "Rede e internet · Abrir no Windows" : "Dispositivos · Abrir no Windows"
            onClicked: {if(panel.section === 1 ? panel.bridge.networkSettings() : panel.bridge.bluetoothSettings())panel.requestedClose()}
        }
    }
    Module {
        visible: panel.section === 3
        Caption { text: "Preferências disponíveis"; font.weight: Font.DemiBold }
        Caption { text: "O movimento reduzido acompanha a preferência do Windows."; wrapMode: Text.WordWrap }
    }
    RowLayout {
        Layout.fillWidth: true
        Layout.alignment: Qt.AlignHCenter
        spacing: 6
        Item { Layout.fillWidth: true }
        ComboBox {
            id: picker
            objectName: "controlSectionPicker"
            implicitWidth: 146; implicitHeight: 30
            model: ["Controles","Rede","Bluetooth","Ajustes"]
            currentIndex: panel.section
            displayText: panel.section === 0 ? "Mais controles" : currentText
            font.family: panel.labelFont; font.pixelSize: 12
            Accessible.name: "Seção da central"
            contentItem: Label {
                leftPadding: 12; rightPadding: 25
                text: picker.displayText; font: picker.font
                color: Tokens.ink; verticalAlignment: Text.AlignVCenter; elide: Text.ElideRight
            }
            indicator: LinuxControlSymbol {
                x: picker.width - width - 10; y: (picker.height-height)/2
                width: 14; height: 14; name: "down"; ink: Tokens.lightInk
            }
            background: Glass {
                corner: 15; hovered: picker.hovered; pressed: picker.down
                Rectangle { anchors.fill: parent; radius: 15; color: "transparent"; visible: picker.visualFocus; border.width: 1; border.color: Tokens.focus }
            }
            delegate: ItemDelegate {
                required property string modelData
                required property int index
                width: picker.width
                text: modelData
                font: picker.font
                highlighted: picker.highlightedIndex === index
                contentItem: Label { text: modelData; color: Tokens.ink; font: picker.font; verticalAlignment: Text.AlignVCenter }
                background: Rectangle { radius: 8; color: parent.highlighted ? "#3e5165" : "transparent" }
            }
            popup.background: Rectangle { radius: 12; color: "#171d28"; border.color: "#42edf4ff" }
            onActivated: index => panel.section=index
        }
        Small { symbol: "controls"; Accessible.name: "Atualizar controles"; onClicked: {panel.bridge.refreshVolume();panel.bridge.refreshDisplay()} }
        Small { symbol: "close"; Accessible.name: "Fechar central"; onClicked: panel.requestedClose() }
        Item { Layout.fillWidth: true }
    }
}

