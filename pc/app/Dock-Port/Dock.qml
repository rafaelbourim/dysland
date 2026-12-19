import QtQuick
import QtQuick.Controls
import "DockMotion.js" as Motion

Item {
    id: root
    property var activeContext: null
    property bool actionsBlocked: false
    property bool reducedMotion: false
    property bool lightAppearance: false
    property real shelfReveal: 1.0
    property bool dockInteractive: true
    enabled: dockInteractive
    // The native window travels offscreen; the QML scene does not move inside its bounds.
    property int contextEpoch: 0
    function dismissContext() {
        contextEpoch++
        if (activeContext) {
            const prior = activeContext
            activeContext = null
            prior.close()
        }
    }
    function dismissTransient() {
        dismissContext()
        for (let i = 0; i < dockRows.count; ++i) {
            const row = dockRows.itemAt(i)
            if (row) row.cancelPreviewDelay()
        }
    }

    function revealKeyboardFocus(item) {
        if (!item || !item.visualFocus || rail.contentWidth <= rail.width)
            return
        const left = item.mapToItem(rail.contentItem, 0, 0).x
        const right = item.mapToItem(rail.contentItem, item.width, 0).x
        const margin = 8
        let x = rail.contentX
        if (left < x + margin)
            x = left - margin
        else if (right > x + rail.width - margin)
            x = right + margin - rail.width
        x = Math.max(rail.originX, Math.min(rail.originX + rail.contentWidth - rail.width, x))
        if (Math.abs(rail.contentX-x) > 0.5) {
            rail.cancelFlick()
            rail.contentX = x
        }
    }
    readonly property var rows: dockBridge.windows
    // One coordinated spring drives plate, offsets and scales. Fixed hit targets
    // keep hovering stable when the artwork translates beneath the pointer.
    property var hoverPointerSpring: Motion.spring(0)
    property var hoverLiftSpring: Motion.spring(0)
    property real hoverX: 0
    property real hoverLift: 0
    readonly property var targets: Motion.continuousTargets(rows.length, hoverX, reducedMotion ? 0 : hoverLift)
    function updateHoverField() {
        if (reducedMotion || !dockInteractive) {
            hoverLiftSpring = Motion.spring(0)
            hoverLift = 0
            hoverFrame.running = false
            return
        }
        if (tracker.hovered) {
            const x = icons.mapFromItem(root, tracker.point.position.x, 0).x
            if (hoverLift < 0.003 && hoverLiftSpring.target === 0) {
                hoverPointerSpring = Motion.spring(x)
                hoverX = x
            }
            hoverPointerSpring.target = x
        }
        hoverLiftSpring.target = tracker.hovered ? 1 : 0
        hoverFrame.running = true
    }
    onReducedMotionChanged: updateHoverField()
    onDockInteractiveChanged: updateHoverField()
    FrameAnimation {
        id: hoverFrame
        running: false
        onTriggered: {
            const dt = Math.min(.05, frameTime)
            const xDone = Motion.step(root.hoverPointerSpring, dt, .105, 1, .035)
            const liftDone = Motion.step(root.hoverLiftSpring, dt,
                root.hoverLiftSpring.target > 0 ? .245 : .345, 1, .001)
            root.hoverX = root.hoverPointerSpring.value
            root.hoverLift = root.hoverLiftSpring.value
            if (xDone && liftDone) running = false
        }
    }
    OriginalPlate {
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 6
        width: Math.min(parent.width - 8, (root.rows.length * 48 + 32) * root.targets.plateScale)
        height: 50
        // Match the Linux fallback until a verified live backdrop is available.
        liquid: false
        lightAppearance: root.lightAppearance
    }
    Flickable {
        id: rail
        anchors.fill: parent
        contentWidth: Math.max(width, root.rows.length * 48 + 32)
        contentHeight: height
        interactive: contentWidth > width
        clip: true
        onContentXChanged: if (tracker.hovered) root.updateHoverField()
        Row {
            id: icons
            anchors.horizontalCenter: parent.horizontalCenter
            anchors.bottom: parent.bottom
            anchors.bottomMargin: 8
            onXChanged: if (tracker.hovered) root.updateHoverField()
            Repeater {
                id: dockRows
                model: root.rows
                delegate: DockAction {
                    id: key
                    objectName: 'dockRow-'+modelData.id
                    required property var modelData
                    required property int index
                    width: 48; height: 48
                    Accessible.name: modelData.title
                    Accessible.onPressAction: if (enabled && root.dockInteractive) dockBridge.openWindow(modelData.id)
                    focusIndicatorColor: root.lightAppearance ? "#294760" : "#cce1f7ff"
                    onVisualFocusChanged: if (visualFocus) Qt.callLater(root.revealKeyboardFocus, key)
                    enabled: !root.actionsBlocked
                    opacity: root.actionsBlocked ? .92 : (enabled ? 1 : .6)
                    readonly property bool running: modelData.running
                    onClicked: dockBridge.openWindow(modelData.id)
                    function showContext() {
                        dockBridge.closePreview()
                        pinMenu.frozenRows = dockBridge.contextRows(key.modelData.id)
                        if (key.modelData.pinnable || pinMenu.frozenRows.length) {
                            root.dismissContext()
                            pinMenu.epoch=root.contextEpoch
                            root.activeContext=pinMenu
                            pinMenu.popup()
                        }
                    }
                    onContextRequested: showContext()
                    Keys.onPressed: function(event) {
                        if (event.key === Qt.Key_Menu || (event.key === Qt.Key_F10 && (event.modifiers & Qt.ShiftModifier))) {
                            showContext()
                            event.accepted = true
                        } else if (running && event.key === Qt.Key_Down) {
                            if (!dockBridge.keyboardCard(key.modelData.id, "select")) {
                                showPreview()
                                dockBridge.keyboardCard(key.modelData.id, "select")
                            }
                            delay.stop()
                            event.accepted = true
                        } else if (running && event.key === Qt.Key_Left) {
                            event.accepted = dockBridge.keyboardCard(key.modelData.id, "left")
                        } else if (running && event.key === Qt.Key_Right) {
                            event.accepted = dockBridge.keyboardCard(key.modelData.id, "right")
                        } else if (running && (event.key === Qt.Key_Enter || event.key === Qt.Key_Return)) {
                            event.accepted = dockBridge.keyboardCard(key.modelData.id, "activate")
                        } else if (running && event.key === Qt.Key_PageUp) {
                            event.accepted = dockBridge.navigatePreview(key.modelData.id, "previous")
                        } else if (running && event.key === Qt.Key_PageDown) {
                            event.accepted = dockBridge.navigatePreview(key.modelData.id, "next")
                        } else if (running && event.key === Qt.Key_Escape) {
                            event.accepted = dockBridge.navigatePreview(key.modelData.id, "dismiss")
                        }
                    }
                    Menu {
                        id: pinMenu
                        objectName: "dockContextMenu"
                        property var frozenRows: []
                        property int epoch: -1
                        function stillCurrent() { return root.activeContext === pinMenu && epoch === root.contextEpoch }
                        popupType: Popup.Window
                        onClosed: if (root.activeContext===pinMenu) root.activeContext=null
                        MenuItem {
                            visible: key.modelData.pinnable
                            height: visible ? implicitHeight : 0
                            text: key.modelData.pinned ? "Desafixar do Dock" : "Fixar no Dock"
                            onTriggered: { if (pinMenu.stillCurrent()) dockBridge.togglePin(key.modelData.id) }
                        }
                        Instantiator {
                            model: pinMenu.frozenRows
                            delegate: Menu {
                                id: taskActions
                                required property var modelData
                                objectName: "dockTaskMenu-"+modelData.id
                                title: modelData.title
                                MenuItem {
                                    objectName: "dockFocus-"+taskActions.modelData.id
                                    text: "Ativar janela"
                                    onTriggered: { if (pinMenu.stillCurrent()) dockBridge.contextWindowAction(key.modelData.id,taskActions.modelData.id,"focus") }
                                }
                                MenuItem {
                                    objectName: "dockClose-"+taskActions.modelData.id
                                    text: "Fechar janela"
                                    onTriggered: { if (pinMenu.stillCurrent()) dockBridge.contextWindowAction(key.modelData.id,taskActions.modelData.id,"close") }
                                }
                            }
                            onObjectAdded: (index,item) => pinMenu.insertMenu(index+1,item)
                            onObjectRemoved: (index,item) => pinMenu.removeMenu(item)
                        }
                    }
                    contentItem: Item {
                        transform: Translate { x: root.targets.offsets[key.index] || 0 }
                        Image {
                            anchors.horizontalCenter: parent.horizontalCenter
                            anchors.bottom: parent.bottom
                            anchors.bottomMargin: 6
                            width: 36; height: 36
                            id: appIcon
                            source: key.modelData.icon || Qt.resolvedUrl("assets/app-fallback.svg")
                            sourceSize.width: 72
                            sourceSize.height: 72
                            Image {
                                anchors.fill: parent
                                visible: appIcon.status === Image.Error
                                source: Qt.resolvedUrl("assets/app-fallback.svg")
                                sourceSize.width: 72; sourceSize.height: 72
                                smooth: true
                            }
                            fillMode: Image.PreserveAspectFit
                            smooth: true
                            mipmap: true
                            transformOrigin: Item.Bottom
                            property real pressFactor: key.down ? .92 : 1
                            Behavior on pressFactor {
                                enabled: !root.reducedMotion
                                NumberAnimation { duration: 100; easing.type: Easing.OutCubic }
                            }
                            scale: (root.targets.scales[key.index] || 1) * pressFactor
                        }
                        Rectangle {
                            visible: key.running
                            anchors.horizontalCenter: parent.horizontalCenter
                            anchors.bottom: parent.bottom
                            width: 4; height: 4; radius: 2
                            color: root.lightAppearance ? (key.modelData.active ? "#244c6a" : "#596c7c") : (key.modelData.active ? "#e1f8ff" : "#85d2e5ee")
                        }
                    }
                    onHoveredChanged: {
                        if (hovered && running) delay.start()
                        else { delay.stop(); if (running) dockBridge.leavePreview() }
                    }
                    function cancelPreviewDelay() { delay.stop() }
                    function showPreview() {
                        const position = key.mapToItem(root, key.width / 2, 0)
                        dockBridge.previewWindow(key.modelData.id, Math.round(position.x), Math.round(position.y))
                    }
                    Timer {
                        id: delay
                        interval: 510
                        onTriggered: key.showPreview()
                    }
                    ToolTip.visible: hovered && !running
                    ToolTip.delay: 550
                    ToolTip.text: modelData.title
                }
            }
        }
    }
    HoverHandler {
        id: tracker
        acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad | PointerDevice.Stylus
        onHoveredChanged: root.updateHoverField()
        onPointChanged: if (hovered) root.updateHoverField()
    }
}
