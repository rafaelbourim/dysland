import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: root
    implicitHeight: 28
    property date now: new Date()
    property bool reducedMotion: false
    readonly property string foregroundTitle: shellBar.activeTitle
    readonly property bool tinted: shellBar.covered
    readonly property bool controlCenterVisible: controlCenterPopup.opened
    readonly property bool calendarVisible: clockPopup.opened
    readonly property real calendarWidth: clockPopup.width
    readonly property date calendarMonth: calendar.shownDate
    readonly property string clockText: now.toLocaleString(Qt.locale("pt_BR"),
                                                         width < 780 ? "HH:mm" : "ddd, d MMM  HH:mm")

    readonly property color barInk: "#ffffff"
    readonly property color barContrast: tinted ? "#d21a1d26" : "#b0161922"

    QtObject { id: barFont; property string name: "Segoe UI" }

    Timer {
        interval: 1000
        repeat: true
        running: root.visible
        onTriggered: root.now = new Date()
    }

    Rectangle {
        anchors.fill: parent
        objectName: "barTintSurface"
        color: root.barContrast
        Behavior on color { enabled: !root.reducedMotion; ColorAnimation { duration: 110 } }
        BarGlass { anchors.fill: parent; opacity: root.tinted ? 1 : .45 }
    }

    property var requestedPanel: null

    function dismissPanels() {
        requestedPanel = null
        shellBar.closeWindowMenu()
        for (const panel of [clockPopup, networkPopup, batteryPopup, controlCenterPopup, windowsPopup]) panel.close()
    }

    function guardPanel(panel) {
        // Qt may remap Popup.Window when the owner moves. Never treat it as a new open.
        if (panel.visible && (panelsBlocked || panel !== requestedPanel)) {
            panel.close()
        }
    }

    function panelClosed(panel) {
        if (panel === requestedPanel) requestedPanel = null
    }

    readonly property bool panelsBlocked: shellBar.panelsBlocked
    readonly property bool allPanelsHidden: !clockPopup.visible && !networkPopup.visible &&
        !batteryPopup.visible && !controlCenterPopup.visible && !windowsPopup.visible
    onPanelsBlockedChanged: if (panelsBlocked) dismissPanels()

    function togglePanel(target) {
        if (panelsBlocked) return
        for (const panel of [clockPopup, networkPopup, batteryPopup, controlCenterPopup, windowsPopup]) {
            if (panel !== target) panel.close()
        }
        if (requestedPanel === target) {
            requestedPanel = null
            target.close()
        } else {
            shellBar.claimPanel()
            requestedPanel = target
            target.open()
        }
    }

    component StatusButton: Button {
        id: statusButton
        property string glyph
        property int batteryLevel: 100
        property bool charging: false
        property bool selected: false
        implicitWidth: 29
        implicitHeight: 24
        padding: 0
        hoverEnabled: true
        contentItem: Item {
            StatusIcon {
                anchors.centerIn: parent
                width: statusButton.glyph === "battery" ? 22 : 17
                height: 17; kind: statusButton.glyph
                level: statusButton.batteryLevel; charging: statusButton.charging
                ink: kind === "battery" && level <= 15 && !charging ? "#ff897d" : "#f4f6fa"
            }
        }
        background: Rectangle {
            radius: 12
            color: statusButton.down ? "#4cffffff" : statusButton.selected ? "#32ffffff"
                   : statusButton.hovered || statusButton.visualFocus ? "#1cffffff" : "transparent"
            Behavior on color { enabled: !root.reducedMotion; ColorAnimation { duration: 90 } }
        }
    }

    component StatusPopup: Popup {
        id: statusPanel
        onVisibleChanged: if (visible) Qt.callLater(root.guardPanel, statusPanel)
        onOpened: root.guardPanel(statusPanel)
        onClosed: root.panelClosed(statusPanel)
        parent: root
        y: root.height + 4
        x: Math.max(0, root.width - width - 8)
        width: Math.min(272, root.width)
        padding: 14
        popupType: Popup.Window
        closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside
        focus: true
        background: Rectangle { color: "#f32a303c"; radius: 16; border.width: 1; border.color: "#30ffffff" }
    }

    WindowArrangementMenu {
        id: windowsPopup
        reducedMotion: root.reducedMotion
        sessionAllowed: !root.panelsBlocked && root.requestedPanel === windowsPopup
        onVisibleChanged: if (visible) Qt.callLater(root.guardPanel, windowsPopup)
        onOpened: root.guardPanel(windowsPopup)
        onClosed: root.panelClosed(windowsPopup)
        parent: root
        bridge: shellBar
        labelFont: barFont.name
        x: Math.max(0, Math.min(windowsButton.mapToItem(root,0,0).x,root.width-width))
        y: root.height + 4
        width: Math.min(294,root.width)
    }
    StatusPopup {
        id: controlCenterPopup
        objectName: "controlCenterPopup"
        width: Math.max(1, Math.min(360, root.width - 16))
        padding: 8
        onClosed: if (root.requestedPanel !== controlCenterPopup) { centralContent.section = 0; centralStage.reveal = 0 }
        onOpened: { shellBar.refreshVolume(); shellBar.refreshDisplay() }
        enter: Transition {
            NumberAnimation { target: centralStage; property: "reveal"; to: 1; duration: root.reducedMotion ? 0 : 340; easing.type: Easing.InOutSine }
        }
        exit: Transition {
            NumberAnimation { target: centralStage; property: "reveal"; to: 0; duration: root.reducedMotion ? 0 : 260; easing.type: Easing.InOutSine }
        }
        // The individual modules supply their own material. No outer plate.
        background: null
        Timer { interval: 1200; repeat: true; running: controlCenterPopup.opened; onTriggered: { shellBar.refreshVolume(); shellBar.refreshDisplay() } }
        contentItem: Item {
            id: centralStage
            property real reveal: 0
            readonly property real panelOffset: -7 * (1 - reveal)
            implicitWidth: centralContent.implicitWidth
            implicitHeight: centralContent.implicitHeight
            // Leave the native popup and the glass sampling area in place.
            ControlCenter {
                id: centralContent
                objectName: "controlCenterSurface"
                anchors.fill: parent
                captureArea: centralStage
                opacity: centralStage.reveal
                scale: 0.962 + 0.038 * centralStage.reveal
                transformOrigin: Item.TopRight
                transform: Translate { y: centralStage.panelOffset }
                enabled: centralStage.reveal > .85
                bridge: shellBar
                mediaBridge: centralMedia
                labelFont: barFont.name
                reducedMotion: root.reducedMotion
                onRequestedClose: controlCenterPopup.close()
            }
        }
    }

    RowLayout {
        anchors.fill: parent
        anchors.leftMargin: 10
        anchors.rightMargin: 10
        spacing: 1

        Image {
            source: "assets/agent-eyes.svg"
            Layout.preferredWidth: 27
            Layout.preferredHeight: 18
            sourceSize.width: 34
            sourceSize.height: 34
            fillMode: Image.PreserveAspectFit
        }
        Text {
            text: root.foregroundTitle || "Luma"
            font.family: barFont.name
            font.pixelSize: 13
            font.weight: Font.DemiBold
            color: root.barInk
            style: Text.Outline
            styleColor: "#9910151d"
            elide: Text.ElideRight
            Layout.fillWidth: true
            Layout.maximumWidth: root.width < 780 ? 180 : 360
        }
        Button {
            id: windowsButton
            objectName: "windowsButton"
                enabled: shellBar.actionsAllowed
            visible: root.width >= 420
            text: qsTr("Janelas")
            implicitHeight:24
            padding:6
            hoverEnabled:true
            Accessible.name: qsTr("Janelas abertas e ações para organizar")
            contentItem: Text {
                text:windowsButton.text; color:root.barInk; font.family:barFont.name
                font.pixelSize:13; font.weight:Font.DemiBold; verticalAlignment:Text.AlignVCenter
            }
            background: Rectangle {
                radius:12
                color:windowsButton.down || windowsPopup.opened?"#32ffffff":
                      windowsButton.hovered || windowsButton.visualFocus?"#1cffffff":"transparent"
                Behavior on color { enabled: !root.reducedMotion; ColorAnimation { duration: 90 } }
            }
            onClicked:root.togglePanel(windowsPopup)
        }
        Item { Layout.fillWidth: true }
        Button {
            id: assistantButton
            objectName: "assistantButton"
            visible: islandActions !== null
            Layout.preferredWidth: 31; Layout.preferredHeight: 24
            padding: 0
            Accessible.name: islandActions && islandActions.expanded ? "Recolher Ilha Luma" : "Abrir Ilha Luma"
            background: Rectangle {
                radius: 11
                color: assistantButton.down ? "#4cffffff" : islandActions && islandActions.expanded ? "#32ffffff" :
                       assistantButton.hovered || assistantButton.visualFocus ? "#1cffffff" : "transparent"
            }
            contentItem: Item {
                Image {
                    source: "assets/agent-eyes.svg"
                    width: 22; height: 20
                    fillMode: Image.PreserveAspectFit
                    anchors.centerIn: parent
                }
            }
            onClicked: {
                if (!islandActions) return
                root.dismissPanels()
                shellBar.claimPanel()
                islandActions.toggle()
            }
        }
        Button {
            id: controlsButton
            objectName: "controlCenterButton"
            Layout.preferredWidth: 30; Layout.preferredHeight: 24
            padding: 0; hoverEnabled: true
            Accessible.name: "Central de Controle"
            background: Rectangle {
                radius: 11
                color: controlsButton.down || controlCenterPopup.opened ? "#32ffffff" : controlsButton.hovered || controlsButton.visualFocus ? "#1cffffff" : "transparent"
            }
            contentItem: Item {
                Image { source:"assets/controls.svg"; width:18; height:18; fillMode:Image.PreserveAspectFit; anchors.centerIn:parent }
            }
            onClicked: root.togglePanel(controlCenterPopup)
        }
        StatusButton {
            id: batteryButton
            objectName: "batteryButton"
                enabled: shellBar.actionsAllowed
            glyph: "battery"
            batteryLevel: shellBar.batteryLevel
            charging: shellBar.charging
            visible: batteryLevel >= 0
            Accessible.name: visible ? qsTr("Bateria, %1%").arg(batteryLevel) : ""
            selected: batteryPopup.opened
            onClicked: root.togglePanel(batteryPopup)
        }
        StatusButton {
            id: networkButton
            objectName: "networkButton"
                enabled: shellBar.actionsAllowed
            glyph: shellBar.networkKind
            Accessible.name: qsTr("Rede: %1").arg(shellBar.networkLabel)
            selected: networkPopup.opened
            onClicked: root.togglePanel(networkPopup)
        }
        Button {
            id: clockButton
            objectName: "clockButton"
            text: root.clockText
            Accessible.name: "Data, hora e calendário"
            Layout.preferredHeight: 24
            topPadding: 0
            bottomPadding: 0
            leftPadding: 8
            rightPadding: 8
            hoverEnabled: true
            font.family: barFont.name
            font.pixelSize: 13
            font.weight: Font.DemiBold
            contentItem: Text {
                text: clockButton.text
                font: clockButton.font
                color: root.barInk
                style: Text.Outline
                styleColor: "#9910151d"
                verticalAlignment: Text.AlignVCenter
            }
            background: Rectangle {
                radius: 12
                color: clockButton.down ? "#4cffffff" : clockPopup.opened ? "#32ffffff"
                      : clockButton.hovered || clockButton.visualFocus ? "#1cffffff" : "transparent"
                Behavior on color { enabled: !root.reducedMotion; ColorAnimation { duration: 90 } }
            }
            onClicked: {
                calendar.shownDate = new Date()
                root.togglePanel(clockPopup)
            }
        }
    }

    Popup {
        id: clockPopup
        onVisibleChanged: if (visible) Qt.callLater(root.guardPanel, clockPopup)
        onOpened: root.guardPanel(clockPopup)
        onClosed: root.panelClosed(clockPopup)
        objectName: "clockPopup"
        parent: root
        x: Math.max(0, root.width - width - 8)
        y: root.height + 4
        width: Math.min(310, root.width)
        padding: 18
        popupType: Popup.Window
        closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside
        focus: true
        background: Rectangle { color: "#f32a303c"; radius: 18; border.width: 1; border.color: "#30ffffff" }
        contentItem: CalendarPanel { id: calendar; fontFamily: barFont.name; today: root.now }
    }
    StatusPopup {
        id: networkPopup
        objectName: "networkPopup"
        contentItem: ColumnLayout {
            spacing: 8
            Text { text: qsTr("Rede"); color: "#f4f6fa"; font.family: barFont.name; font.bold: true }
            Text { objectName: "networkStatus"; text: shellBar.networkLabel; color: "#c6cfde"; font.family: barFont.name }
            Button {
                Layout.fillWidth: true
                text: qsTr("Configurações de rede do Windows")
                onClicked: { networkPopup.close(); shellBar.networkSettings() }
            }
        }
    }
    StatusPopup {
        id: batteryPopup
        objectName: "batteryPopup"
        contentItem: ColumnLayout {
            spacing: 5
            Text { text: qsTr("Bateria • %1%").arg(shellBar.batteryLevel); color: "#f4f6fa"; font.family: barFont.name; font.bold: true }
            Text { text: shellBar.charging ? qsTr("Carregando") : shellBar.onAC ? qsTr("Conectado à energia") : qsTr("Usando bateria")
                   color: "#c6cfde"; font.family: barFont.name }
        }
    }
}


