import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Luma.Media 1.0
import "original"
import "original/IslandMotion.js" as IslandMotion
import "original/IslandPalette.js" as IslandPalette

// Ordinary inline Island extracted from the installed Main.qml; unknown
// activities do not get fabricated controls. The local timer has its own bridge.
FocusScope {
    id: agent
    objectName: "islandWindows"
    LumaStyle { id: tokens }

    property real monitorWidth: 1000
    property real monitorHeight: 620
    property real ordinaryRevealProgress: 0
    property bool ordinaryMotionActive: false
    signal prepareNativeMotion()
    property bool islandExpanded: false
    // One page is authoritative. No sequence of partially applied boolean states.
    property string activePage: "conversation"
    property string destinationPage: ""
    property string afterLibrary: ""
    property string pagePhase: ""
    property real pageOpacity: 1
    readonly property bool pageMoving: pagePhase !== ""
    readonly property bool timerPage: activePage === "timers"
    readonly property bool mediaPage: activePage === "media" || lyricsPanelOpen || mixerOpen
    readonly property string plannerPage: ["agenda","shelf","usb","recorder","eq"].indexOf(activePage)>=0 ? activePage : ""
    readonly property bool mixerOpen: activePage === "mixer"
    readonly property bool lyricsPanelOpen: activePage === "lyrics"
    readonly property bool lyricsEngaged: lyricsPanelOpen && mediaPage && !mixerOpen && libraryReveal < .05 && islandWidth >= 500
    onLyricsEngagedChanged: luma.lyrics.setOpen(lyricsEngaged && islandExpanded)
    onIslandExpandedChanged: {
        luma.lyrics.setOpen(lyricsEngaged && islandExpanded)
    }
    onMediaPageChanged: if (!mediaPage) {
        libraryReturnCompact = false
        libraryOpen = false
        libraryAnimation.stop()
        libraryReveal = 0
    }

    readonly property var nowPlaying: luma.media.snapshot
    readonly property bool hasMedia: !!nowPlaying.title && monitorWidth >= 264
    readonly property bool hasRecording: luma.recorder.active
    readonly property bool compactMedia: hasMedia && !hasTimer && !hasRecording
    readonly property bool spotifyMedia: (nowPlaying.playerName || "").toLowerCase() === "spotify"
    property bool libraryOpen: false
    property bool libraryReturnCompact: false
    property real libraryReveal: 0
    property rect libraryStart: Qt.rect(28, 66, 68, 68)
    property var libraryCover: null
    readonly property real libraryW: Math.min(368,Math.max(172,Math.floor((monitorWidth-24)*.4)))
    readonly property real libraryH: Math.min(448,Math.max(200,monitorHeight-25))
    readonly property real libraryGap: 14
    readonly property real librarySpace: (libraryW + libraryGap) * libraryReveal
    readonly property real libraryCompactedWidth: Math.min(conversationSurfaceWidth, Math.max(220,monitorWidth-20-libraryW-libraryGap))
    readonly property bool libraryAvailable: spotifyMedia && monitorWidth >= 520
    property string libraryArt: ""
    function startLibrary(target) {
        libraryAnimation.stop()
        if (luma.reducedMotion) {
            libraryReveal = target
            finishLibrary()
            return
        }
        libraryAnimation.from = libraryReveal
        libraryAnimation.to = target
        libraryAnimation.duration = Math.max(70,Math.round((target ? 500 : 410) * Math.sqrt(Math.abs(target-libraryReveal))))
        libraryAnimation.start()
    }
    function finishLibrary() {
        if (libraryOpen) {
            spotifyOpen.focus = true
            spotifyOpen.forceActiveFocus()
        } else if (afterLibrary) {
            const next = afterLibrary
            afterLibrary = ""
            goTo(next)
        } else if (libraryReturnCompact) {
            libraryReturnCompact = false
            setExpanded(false)
        } else if (libraryCover) {
            coverButtonFocus()
        }
    }
    function coverButtonFocus() { sharedPlayer.focusPlaylistButton() }
    function toggleLibrary(artwork) {
        if (!libraryAvailable || mixerOpen || pageMoving) return
        if (libraryOpen) { closeLibrary(); return }
        if (!artwork || artwork.width < 1) return
        if (libraryReveal < .001) {
            let p=artwork.mapToItem(surface,0,0)
            libraryStart=Qt.rect(p.x,p.y,artwork.width,artwork.height)
            libraryCover=artwork
            libraryArt=nowPlaying.coverData || ""
            libraryReturnCompact=!islandExpanded
        }
        if (!islandExpanded) showMedia()
        libraryOpen=true
        startLibrary(1)
    }
    function closeLibrary() {
        if (!libraryOpen && libraryReveal <= .001) return
        libraryOpen=false
        startLibrary(0)
    }
    NumberAnimation {
        id: libraryAnimation
        target: agent; property: "libraryReveal"
        easing.type: Easing.BezierSpline
        easing.bezierCurve: [.28,.0,.22,1,1,1]
        onFinished: agent.finishLibrary()
    }
    property bool conversationLoaded: false
    function sendDraft() {
        if (lumaChat.enabled && lumaChat.send(entry.text)) {
            entry.clear()
            return true
        }
        return false
    }
    readonly property var activeTimer: luma.controlSystem.currentTimer
    readonly property bool hasTimer: !!activeTimer.id
    readonly property real travelProgress: ordinaryRevealProgress
    function smoothBand(low, high, value) {
        const p = Math.max(0,Math.min(1,(value-low)/(high-low)))
        return p*p*(3-2*p)
    }
    function fadeBetween(low, high) { return smoothBand(low,high,travelProgress) }
    readonly property real compactInk: 1-fadeBetween(.04,.29)
    readonly property real compactPlayerInk: 1-fadeBetween(.12,.64)
    readonly property real auxiliaryToolbarInk: 1-smoothBand(.14,.56,libraryReveal)
    readonly property real coverHomeInk: 1-.72*smoothBand(0,.24,libraryReveal)*(1-smoothBand(.31,.78,libraryReveal))
    readonly property real mediaToolbarWidth: conversationSurfaceWidth
    readonly property real contentFade: fadeBetween(.44,.95)*pageOpacity
    readonly property real mediaFade: fadeBetween(.66,.98)*pageOpacity
    readonly property real transitionSlide: (pagePhase==="out" ? -5 : 6)*(1-pageOpacity)
    readonly property bool routeInteractive: islandExpanded && !moving && (!pageMoving || (pagePhase==="in" && pageOpacity>=.96))
    property real compactSurfaceWidth: Math.min(hasRecording ? 420 : hasTimer || compactMedia ? 420 : 152, Math.max(1, monitorWidth - 20))
    Behavior on compactSurfaceWidth {
        enabled: !luma.reducedMotion && !agent.moving
        NumberAnimation { id: compactResize; duration: 290; easing.type: Easing.OutCubic }
    }
    readonly property real compactDecisionHeight: 44
    readonly property bool hasAdvancedPanel: !!plannerPage || timerPage || mediaPage
    readonly property real panelFade: fadeBetween(.60,.98)*pageOpacity
    readonly property real adaptiveHeader: conversationSurfaceWidth < 375 ? 14 : 24
    readonly property real conversationSurfaceWidth: Math.min(mediaPage && lyricsPanelOpen ? 740 : 680, Math.max(1, monitorWidth - 20))
    readonly property real standardIslandHeight: Math.min(620, monitorHeight)
    readonly property real conversationChromeHeight: 135 + composer.implicitHeight
    readonly property real desiredSurfaceHeight: Math.max(44, Math.min(standardIslandHeight - 28,
                      Math.max(plannerPage === "agenda" ? agendaPanel.preferredHeight + 64 : (plannerPage === "shelf" || plannerPage === "usb") ? 372 : plannerPage === "recorder" ? 368 : plannerPage === "eq" ? 422 : mediaPage ? (mixerOpen ? 333 : lyricsPanelOpen ? 352 : 268) : timerPage ? 334 : 190, conversationChromeHeight + history.contentHeight)))
    property real expandedWidth: conversationSurfaceWidth
    property real conversationSurfaceHeight: desiredSurfaceHeight
    Behavior on expandedWidth {
        enabled: !luma.reducedMotion && agent.islandExpanded && !agent.moving
        NumberAnimation { id: sectionWidthMotion; duration: 230; easing.type: Easing.OutCubic }
    }
    Behavior on conversationSurfaceHeight {
        enabled: !luma.reducedMotion && agent.islandExpanded && !agent.moving
        NumberAnimation { id: sectionHeightMotion; duration: 230; easing.type: Easing.OutCubic }
    }
    readonly property real islandWidth: IslandMotion.mix(compactSurfaceWidth, IslandMotion.mix(expandedWidth,libraryCompactedWidth,libraryReveal), travelProgress)
    readonly property real islandHeight: IslandMotion.mix(compactDecisionHeight,conversationSurfaceHeight,travelProgress) + Math.max(0,libraryH+12-conversationSurfaceHeight)*libraryReveal
    readonly property real islandRadius: IslandMotion.radius(travelProgress)
    readonly property bool moving: ordinaryMotionActive
    readonly property bool sectionSizing: sectionWidthMotion.running || sectionHeightMotion.running
    readonly property bool nativeResizing: moving || pageMoving || sectionSizing || compactResize.running || libraryAnimation.running
    readonly property real nativeMotionWidth: Math.min(monitorWidth, (libraryOpen || libraryReveal > .001 ?
        Math.max(expandedWidth,libraryCompactedWidth + libraryW + libraryGap) :
        pageMoving ? Math.min(740,monitorWidth-20) : (moving || sectionSizing) ? Math.max(420,conversationSurfaceWidth,expandedWidth) : 420) + 24)
    readonly property real nativeMotionHeight: Math.min(monitorHeight, Math.max(footprintHeight,
        (libraryOpen || libraryReveal > .001 ? Math.max(libraryH+12, desiredSurfaceHeight, conversationSurfaceHeight) :
         pageMoving ? standardIslandHeight : (moving || sectionSizing) ? Math.max(compactDecisionHeight, desiredSurfaceHeight, conversationSurfaceHeight) : compactDecisionHeight) + 14))
    readonly property real footprintWidth: Math.ceil(islandWidth + librarySpace)
    readonly property real footprintHeight: Math.ceil(islandHeight + 10)
    // The native canvas does not resize or recenter while QML changes size.
    readonly property real stableCanvasWidth: Math.min(monitorWidth, Math.max(740, 2*(libraryW + libraryGap) + 740) + 24)
    readonly property real stableCanvasHeight: Math.min(monitorHeight, standardIslandHeight + 12)
    implicitWidth: footprintWidth
    implicitHeight: footprintHeight

    function focusOpened() { if (plannerPage) plannerBack.forceActiveFocus(); else if (mixerOpen) mixerPanel.focusClose(); else if (mediaPage) mediaLyricsControl.forceActiveFocus(); else if (timerPage) backFromTimers.forceActiveFocus(); else entry.forceActiveFocus(); }
    function commitPage(next) {
        activePage = next
        if (next==="conversation") conversationLoaded = true
    }
    function settlePage() {
        pageAnimation.stop()
        destinationPage = ""
        pageOpacity = 1
        pagePhase = ""
        if (islandExpanded && !moving) focusOpened()
    }
    function runPageFade(target,duration) {
        pageAnimation.stop()
        pageAnimation.from = pageOpacity
        pageAnimation.to = target
        pageAnimation.duration = Math.max(52,Math.round(duration*Math.sqrt(Math.abs(target-pageOpacity))))
        pageAnimation.start()
    }
    function goTo(next) {
        if ((libraryOpen || libraryReveal>.001) && next!==activePage) {
            afterLibrary = next
            libraryReturnCompact = false
            if (libraryOpen) closeLibrary()
            return
        }
        if (!islandExpanded || luma.reducedMotion) {
            if (next!==activePage) commitPage(next)
            settlePage()
            if (!islandExpanded) setExpanded(true)
            return
        }
        if (next===activePage && !pageMoving) { focusOpened(); return }
        destinationPage = next
        if (pagePhase==="out") return          // most recent intent wins
        if (next===activePage) {
            pagePhase="in"
            runPageFade(1,190)
            return
        }
        pagePhase="out"
        prepareNativeMotion()
        runPageFade(0,105)
    }
    function finishPageFade() {
        if (pagePhase==="out") {
            if (!islandExpanded) { pagePhase="closing"; return }
            if (destinationPage && destinationPage!==activePage) commitPage(destinationPage)
            pagePhase="in"
            runPageFade(1,215)
        } else if (pagePhase==="in") settlePage()
    }
    NumberAnimation {
        id: pageAnimation; target: agent; property: "pageOpacity"
        easing.type: Easing.InOutCubic
        onFinished: agent.finishPageFade()
    }
    function showPlanner(page) {
        if (page === "usb") {
            if (luma.usb.available) goTo(page)
            return
        }
        if (page === "eq" ? !luma.equalizer.available : page === "recorder" ? !luma.recorder.available : (!luma.plannerEnabled || (page !== "agenda" && page !== "shelf"))) return
        if (page === "agenda") luma.agenda.refresh()
        if (page === "eq") luma.equalizer.refresh()
        goTo(page)
    }
    function showMedia() { if (hasMedia) goTo("media") }
    function showMixer() { if (luma.mixer.available) goTo("mixer") }
    onHasMediaChanged: if (!hasMedia && mediaPage && !mixerOpen) {
        if (islandExpanded) showConversation()
        else commitPage("conversation")
    }
    function showTimers() { goTo("timers") }
    function foldFromBar() { setExpanded(false) }
    function showConversation() { goTo("conversation") }
    function timerLabel(remaining) { return Math.floor(remaining / 60) + ":" + ("0" + remaining % 60).slice(-2); }

    function setExpanded(expand) {
        if (!expand && (libraryOpen || libraryReveal>.001)) {
            afterLibrary = ""
            libraryReturnCompact = true
            if (libraryOpen) closeLibrary()
            return
        }
        if (expand === islandExpanded) return
        if (!expand && pageMoving) {
            pageAnimation.stop()
            destinationPage = ""
            // Preserve the current fade through the shell's close; discard pending routes.
            pagePhase = "closing"
        }
        revealAnimation.stop()
        islandExpanded = expand
        const target = expand ? 1 : 0
        const distance = Math.abs(target-ordinaryRevealProgress)
        if (luma.reducedMotion || distance < .001) {
            finishReveal()
            return
        }
        ordinaryMotionActive = true
        prepareNativeMotion()
        revealAnimation.from = ordinaryRevealProgress
        revealAnimation.to = target
        revealAnimation.duration = Math.max(100, Math.round((expand ? 450 : 350)*Math.sqrt(distance)))
        revealAnimation.start()
    }
    function finishReveal() {
        ordinaryRevealProgress = islandExpanded ? 1 : 0
        ordinaryMotionActive = false
        if (islandExpanded) {
            if (pagePhase==="closing") settlePage()
            else if (!pageMoving) focusOpened()
        } else {
            if (mixerOpen) commitPage(hasMedia ? "media" : "conversation")
            if (pagePhase==="closing") settlePage()
            face.forceActiveFocus()
        }
    }
    Connections {
        target: luma
        function onReducedMotionChanged() {
            if (!luma.reducedMotion) return
            revealAnimation.stop()
            pageAnimation.stop()
            if (agent.islandExpanded && agent.destinationPage) agent.commitPage(agent.destinationPage)
            agent.settlePage()
            agent.finishReveal()
        }
    }
    NumberAnimation {
        id: revealAnimation; target: agent; property: "ordinaryRevealProgress"
        easing.type: Easing.BezierSpline
        easing.bezierCurve: [.28,.09,.20,1,1,1]
        onFinished: agent.finishReveal()
    }
    Shortcut { sequence: "Escape"; enabled: agent.islandExpanded; onActivated: if (agent.libraryOpen) agent.closeLibrary(); else agent.setExpanded(false) }

    IslandSurface {
        id: surface; objectName: "islandSurface"
        // Keep the island centered; shift only as much as needed to fit the companion on narrow screens.
        x: Math.max((agent.width-width)/2, agent.librarySpace); y: 10
        width: agent.islandWidth; height: agent.islandHeight
        radius: agent.islandRadius
        Item {
            id: body; anchors.fill: parent
            // Match movement of the same original face from the idle center to the toolbar slot.
            LumaEyes {
                id: eyes; objectName: "islandEyes"; z: 3
                readonly property real dock: Math.max(0, Math.min(1, agent.travelProgress))
                readonly property real headerX: (body.width-width)/2
                readonly property real headerY: 9 + 15*agent.travelProgress
                readonly property real targetX: agent.mediaPage && !agent.mixerOpen ? (body.width-width)/2 : agent.adaptiveHeader + (48-width)/2
                readonly property real targetY: agent.mediaPage && !agent.mixerOpen ? 15 : conversation.y + header.y + (34-height)/2
                x: IslandMotion.mix(headerX, targetX, dock)
                y: IslandMotion.mix(headerY, targetY, dock)
                Behavior on x { enabled: agent.pageMoving && !agent.moving && !luma.reducedMotion; NumberAnimation { duration: 205; easing.type: Easing.OutCubic } }
                Behavior on y { enabled: agent.pageMoving && !agent.moving && !luma.reducedMotion; NumberAnimation { duration: 205; easing.type: Easing.OutCubic } }
                scale: 1 + 0.26 * dock
                awake: agent.visible
                busy: luma.busy; listening: luma.listening
                reducedMotion: luma.reducedMotion; hovered: face.containsMouse && face.enabled
            }
            MouseArea {
                id: face; objectName: "islandFaceTarget"; z: 4
                readonly property bool hasCapsule: agent.compactMedia || agent.hasTimer || agent.hasRecording
                x: hasCapsule ? Math.max(0,(body.width-width)/2) : 0
                width: hasCapsule ? Math.min(68, body.width) : body.width
                height: body.height
                enabled: !agent.islandExpanded; hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                activeFocusOnTab: true
                Accessible.role: Accessible.Button
                Accessible.name: "Abrir conversa com Luma"
                Accessible.onPressAction: agent.showConversation()
                onClicked: agent.showConversation()
                Keys.onReturnPressed: agent.showConversation()
                Keys.onSpacePressed: agent.showConversation()
            }
            Button {
                id: compactTimer
                objectName: "compactIslandTimer"
                x: agent.hasRecording ? 8 : face.x+face.width+4
                width: Math.max(0, (agent.hasRecording ? face.x-4 : body.width-8) - x)
                y: 5; height: 34; z: 5
                visible: agent.hasTimer && agent.compactInk>.001
                opacity: agent.compactInk
                enabled: visible && !agent.islandExpanded
                text: agent.activeTimer.state === "done" ? "Temporizador concluído" :
                      (agent.activeTimer.state === "paused" ? "Pausado" : "Temporizador") + " · " + agent.timerLabel(agent.activeTimer.remaining || 0)
                Accessible.name: "Abrir " + text
                onClicked: agent.showTimers()
                background: Rectangle { radius: 16; color: compactTimer.down ? IslandPalette.divider : IslandPalette.field; border.width: compactTimer.activeFocus ? 1 : 0; border.color: IslandPalette.ink }
                contentItem: Text { text: compactTimer.text; color: IslandPalette.ink; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter; elide: Text.ElideRight; font.family: luma.fontFamily; font.pixelSize: 12 }
            }
            Button {
                id: recorderCapsule
                objectName: "islandRecorderCapsule"
                x: face.x+face.width+4
                width: Math.max(0,body.width-x-7)
                y: 5; height: 34; z: 5
                visible: agent.hasRecording && agent.compactInk>.001
                opacity: agent.compactInk
                enabled: visible && !agent.islandExpanded
                text: (luma.recorder.running ? "Gravando " : "Pausado ") + Number(luma.recorder.captured).toFixed(0) + " s"
                Accessible.name: "Abrir gravador de ensaio"
                onClicked: agent.showPlanner("recorder")
            }
            Button {
                id: mediaCapsule
                objectName: "openIslandCompactMedia"
                x: agent.libraryAvailable ? 43 : 0
                width: Math.max(0,face.x-x-4); height: body.height
                visible: agent.compactMedia && agent.compactInk>.001
                opacity: agent.compactInk
                enabled: visible && !agent.islandExpanded
                Accessible.name: "Abrir mídia"
                background: Item {}
                contentItem: Item {}
                onClicked: agent.showMedia()
                z: 5
            }
            Item {
                id: mediaDest
                x: 0; y: 0; width: parent.width * (agent.lyricsEngaged ? .60 : 1); height: parent.height
                opacity: agent.mediaFade
                readonly property Item sharedArtworkAnchor: artTarget
                readonly property Item sharedTitleAnchor: titleTarget
                readonly property Item sharedArtistAnchor: artistTarget
                readonly property Item sharedPreviousAnchor: previousTarget
                readonly property Item sharedToggleAnchor: toggleTarget
                readonly property Item sharedNextAnchor: nextTarget
                Item { id: previousTarget; x: 24; y: 180; width: 44; height: 44 }
                Item { id: toggleTarget; x: 75; y: 180; width: 44; height: 44 }
                Item { id: nextTarget; x: 126; y: 180; width: 44; height: 44 }
                Item { id: artTarget; x: 28; y: 63; width: 68; height: 68 }
                Item { id: titleTarget; x: 110; y: 69; width: Math.max(1,parent.width-134); height: 34 }
                Item { id: artistTarget; x: 110; y: 103; width: Math.max(1,parent.width-134); height: 18 }
                IslandSeek {
                    id: mediaSeek
                    objectName: "islandMediaSeek"
                    x: 28; y: 141; width: Math.max(1,parent.width-56); height: 18
                    visible: agent.mediaPage && !agent.mixerOpen && agent.mediaFade>.001 && !!agent.nowPlaying.canSeek
                    enabled: visible && agent.routeInteractive && !luma.media.commandBusy && !luma.media.seekPending
                    Accessible.name: "Posição da faixa"
                    from: Number(agent.nowPlaying.seekMin || 0)
                    to: Math.max(from, Number(agent.nowPlaying.seekMax || 0))
                    stepSize: Math.min(5, Math.max(.001,to-from))
                    snapMode: Slider.NoSnap
                    property bool dirty: false
                    property real wanted: 0
                    property int gestureRevision: -1
                    function syncConfirmed() {
                        if (!pressed) {
                            const position = luma.media.seekPending ? luma.media.seekTarget : Number(agent.nowPlaying.position || 0)
                            value = Math.max(from, Math.min(to, position))
                        }
                    }
                    Component.onCompleted: Qt.callLater(syncConfirmed)
                    Connections {
                        target: luma.media
                        function onChanged() { Qt.callLater(mediaSeek.syncConfirmed) }
                        function onBusyChanged() { if (!luma.media.commandBusy) Qt.callLater(mediaSeek.syncConfirmed) }
                        function onSeekStateChanged() { Qt.callLater(mediaSeek.syncConfirmed) }
                    }
                    onMoved: {
                        wanted = value
                        if (pressed) dirty = true
                        else if (!luma.media.seekForRevision(wanted, luma.media.revision))
                            Qt.callLater(syncConfirmed)
                    }
                    onPressedChanged: {
                        if (pressed) { gestureRevision = luma.media.revision; dirty = false }
                        else if (dirty) {
                            dirty = false
                            if (!enabled || !luma.media.seekForRevision(wanted, gestureRevision))
                                Qt.callLater(syncConfirmed)
                        }
                    }
                    onVisibleChanged: {
                        if (!visible) dirty = false
                        else Qt.callLater(syncConfirmed)
                    }
                }
                Text {
                    objectName: "mediaReadOnlyState"; x: 28; y: 159
                    width: Math.max(1,parent.width-56)
                    visible: agent.mediaPage && !agent.mixerOpen && agent.hasMedia && agent.mediaFade>.001
                    text: luma.media.seekPending ? "Aguardando o player" : (agent.nowPlaying.duration > 0 ? agent.timerLabel(Math.floor(agent.nowPlaying.position)) : "")
                    textFormat: Text.PlainText; elide: Text.ElideRight
                    color: IslandPalette.muted; font.family: luma.fontFamily; font.pixelSize: 11
                }
                Text {
                    x: 28; y: 159; width: Math.max(1,parent.width-56)
                    horizontalAlignment: Text.AlignRight
                    visible: agent.mediaPage && !agent.mixerOpen && agent.nowPlaying.duration > 0 && agent.mediaFade>.001
                    text: agent.timerLabel(Math.floor(agent.nowPlaying.duration))
                    color: IslandPalette.muted; font.family: luma.fontFamily; font.pixelSize: 11
                }
            }
            IslandSelect {
                id: playerPicker
                objectName: "islandFixturePlayerPicker"
                x: mediaDest.width-width-76; y: 187; z: 4
                width: Math.min(166, Math.max(66, agent.islandWidth - 252)); height: 30
                visible: agent.mediaPage && !agent.mixerOpen && agent.mediaToolbarWidth >= 318 && agent.mediaFade>.001 && luma.media.fixturePlayerRows.length > 1
                opacity: agent.mediaFade
                enabled: visible && agent.routeInteractive
                Accessible.name: "Selecionar player"
                textRole: "label"
                model: {
                    const rows = [{label: "Player do sistema", token: 0}];
                    const source = luma.media.fixturePlayerRows;
                    for (let i = 0; i < source.length; ++i) rows.push(source[i]);
                    return rows;
                }
                currentIndex: {
                    const pos = luma.media.fixturePlayerRows.findIndex(row => row.selected);
                    return pos < 0 ? 0 : pos + 1;
                }
                onActivated: function(index) {
                    const row = model[index];
                    if (row) luma.media.selectFixturePlayer(row.token);
                }
            }
            IslandActionButton {
                id: mixerToggle
                objectName: "islandOpenAudioMixer"
                x: mediaDest.width - width - 28; y: 186; height: 32; z: 6
                symbol: "audio"; label: "Abrir mixer de áudio"
                visible: agent.mediaPage && agent.mediaFade>.001 && luma.mixer.available && !agent.mixerOpen
                opacity: agent.mediaFade
                enabled: agent.routeInteractive
                onClicked: agent.showMixer()
            }
            IslandMixerPanel {
                id: mixerPanel
                x: 24; y: 77; width: Math.max(1,parent.width-48); height: Math.max(1,parent.height-95); z: 8
                visible: agent.mixerOpen && agent.panelFade>.001
                opacity: agent.panelFade
                enabled: agent.routeInteractive
                mixer: luma.mixer; family: luma.fontFamily
                onBack: if (agent.hasMedia) agent.showMedia(); else agent.showConversation()
            }
            IslandLyrics {
                x: mediaDest.width+6; y: 64; width: Math.max(1,parent.width-x-26); height: Math.max(1,parent.height-85)
                source: luma.lyrics; media: agent.nowPlaying; reducedMotion: luma.reducedMotion
                visible: agent.lyricsEngaged && agent.mediaFade>.001
                opacity: agent.mediaFade
                enabled: agent.routeInteractive
            }
            SharedIslandPlayer {
                id: sharedPlayer
                objectName: "islandSharedPlayer"
                z: 2; anchors.fill: parent
                media: agent.nowPlaying; destinations: mediaDest
                readOnly: !(agent.nowPlaying.canPlayPause || agent.nowPlaying.canPrevious || agent.nowPlaying.canNext)
                commandBusy: luma.media.commandBusy
                onCommandRequested: function(action) { luma.media.command(action) }
                progress: agent.mediaPage ? Math.max(0, Math.min(1, agent.travelProgress)) : 0
                followsIslandMotion: agent.moving || agent.pageMoving || agent.sectionSizing
                enabled: !agent.pageMoving
                compactWidth: agent.compactSurfaceWidth
                voiceInset: 12
                playlistAvailable: agent.libraryAvailable && !agent.moving && !agent.pageMoving
                artworkOpacity: agent.coverHomeInk
                onPlaylistRequested: artwork => agent.toggleLibrary(artwork)
                compactMinimalControls: agent.compactSurfaceWidth < 312
                visible: !agent.mixerOpen && agent.hasMedia && (agent.mediaPage || (agent.compactMedia && agent.compactSurfaceWidth >= 266 && agent.compactPlayerInk>.001))
                opacity: (agent.mediaPage ? 1 : agent.compactPlayerInk)*agent.pageOpacity
                uiFont: luma.fontFamily
            }
            IslandAgenda {
                id: agendaPanel
                x: 18; y: 80; width: Math.max(1,parent.width-36); height: Math.max(1,parent.height-94)
                source: luma.agenda
                opened: visible
                visible: agent.plannerPage === "agenda" && agent.panelFade>.001
                opacity: agent.panelFade
                enabled: agent.routeInteractive && agent.panelFade>=.95
                onClosed: agent.showConversation()
            }
            WindowsEqualizerPanel {
                x: 18; y: 80; width: Math.max(1,parent.width-36); height: Math.max(1,parent.height-94)
                source: luma.equalizer
                visible: agent.plannerPage === "eq" && agent.panelFade>.001
                opacity: agent.panelFade
                enabled: agent.routeInteractive && agent.panelFade>=.95
            }
            WindowsRecorderPanel {
                x: 18; y: 80; width: Math.max(1,parent.width-36); height: Math.max(1,parent.height-94)
                recorder: luma.recorder
                visible: agent.plannerPage === "recorder" && agent.panelFade>.001
                opacity: agent.panelFade
                enabled: agent.routeInteractive && agent.panelFade>=.95
            }
            IslandActionButton {
                objectName: "openIslandUsbDirect"
                x: Math.max(0, body.width-width-18); y: 17; z: 10
                symbol: "tablet"; label: "Transferências do Galaxy"
                visible: luma.usb.available && agent.islandExpanded &&
                         agent.plannerPage !== "usb" && agent.pageOpacity > .95
                enabled: visible && agent.routeInteractive
                onClicked: agent.showPlanner("usb")
            }
            WindowsUsbPanel {
                id: usbPanel
                objectName: "islandUsbDirectPanel"
                x: 18; y: 72; width: Math.max(1,parent.width-36); height: Math.max(1,parent.height-86)
                bridge: luma.usb; shelf: luma.shelf; uiFont: luma.fontFamily; reducedMotion: luma.reducedMotion
                visible: agent.plannerPage === "usb" && agent.panelFade>.001
                opacity: agent.panelFade
                enabled: agent.routeInteractive && agent.panelFade>=.95
            }
            WindowsShelfPanel {
                id: shelfPanel
                objectName: "islandWindowsShelf"
                x: 18; y: 80; width: Math.max(1,parent.width-36); height: Math.max(1,parent.height-94)
                source: luma.shelf; uiFont: luma.fontFamily; reducedMotion: luma.reducedMotion
                visible: agent.plannerPage === "shelf" && agent.panelFade>.001
                opacity: agent.panelFade
                enabled: agent.routeInteractive && agent.panelFade>=.95
                onBackRequested: agent.showConversation()
            }
            ColumnLayout {
                id: conversation; objectName: "islandConversation"
                x: agent.adaptiveHeader; y: 18
                height: Math.max(0, agent.conversationSurfaceHeight - 42)
                width: Math.max(0, agent.conversationSurfaceWidth - 2*agent.adaptiveHeader)
                spacing: 8
                visible: agent.contentFade > .001 && (!agent.mediaPage || agent.mixerOpen)
                enabled: agent.routeInteractive && agent.contentFade >= .95
                opacity: agent.contentFade
                transform: Translate { y: (1-agent.fadeBetween(.44,.95))*8 + agent.transitionSlide }
                RowLayout {
                    id: expandedControls; objectName: "islandExpandedControls"
                    Layout.fillWidth: true; Layout.preferredHeight: 32; spacing: agent.monitorWidth < 385 ? 3 : 6
                    IslandActionButton {
                        id: timerLaunch; objectName: "openIslandTimers"
                        visible: !agent.plannerPage && !agent.timerPage && !agent.mediaPage; symbol: "timer"; label: "Temporizadores"
                        onClicked: agent.showTimers()
                    }
                    IslandActionButton {
                        objectName: "openIslandMedia"
                        visible: !agent.plannerPage && agent.hasMedia && !agent.timerPage && !agent.mediaPage
                        symbol: "music"; label: "Mídia"; onClicked: agent.showMedia()
                    }
                    IslandActionButton {
                        objectName: "islandOpenMixerWithoutPlayer"
                        visible: !agent.plannerPage && luma.mixer.available && !agent.hasMedia && !agent.mediaPage && !agent.timerPage
                        symbol: "audio"; label: "Mixer"
                        onClicked: agent.showMixer()
                    }
                    IslandActionButton {
                        id: mediaBack; objectName: "backFromMedia"
                        visible: agent.mediaPage && !agent.mixerOpen; symbol: "back"; label: "Voltar à conversa"
                        onClicked: agent.showConversation()
                    }
                    IslandActionButton {
                        objectName: "openIslandAgenda"
                        visible: luma.plannerEnabled && !agent.plannerPage && !agent.mediaPage && !agent.timerPage
                        symbol: "calendar"; label: "Agenda"
                        onClicked: agent.showPlanner("agenda")
                    }
                    IslandActionButton {
                        objectName: "openIslandShelf"
                        visible: luma.plannerEnabled && !agent.plannerPage && !agent.mediaPage && !agent.timerPage
                        symbol: "shelf"; label: "Arquivos"
                        onClicked: agent.showPlanner("shelf")
                    }
                    IslandActionButton {
                        objectName: "openIslandRecorder"
                        visible: luma.recorder.available && !agent.plannerPage && !agent.mediaPage && !agent.timerPage
                        symbol: "record"; label: "Gravador"
                        onClicked: agent.showPlanner("recorder")
                    }
                    IslandActionButton {
                        objectName: "openIslandEqualizer"
                        visible: luma.equalizer.available && !agent.plannerPage && !agent.mediaPage && !agent.timerPage
                        symbol: "controls"; label: "Equalizador"
                        onClicked: agent.showPlanner("eq")
                    }
                    IslandActionButton {
                        id: plannerBack
                        visible: !!agent.plannerPage
                        symbol: "back"; label: "Voltar"
                        onClicked: if(agent.plannerPage === "agenda") agendaPanel.goBack(); else agent.showConversation()
                    }
                    IslandActionButton {
                        id: backFromTimers; objectName: "backFromTimers"
                        visible: agent.timerPage; symbol: "back"; label: "Voltar à conversa"
                        onClicked: agent.showConversation()
                    }
                    IslandActionButton {
                        objectName: "foldIsland"; symbol: "close"; label: "Recolher Ilha"
                        onClicked: agent.setExpanded(false)
                    }
                    Item { Layout.fillWidth: true; Layout.minimumWidth: 0 }
                }
                RowLayout {
                    id: header; objectName: "islandAgentToolbar"
                    Layout.fillWidth: true; Layout.preferredHeight: 36; spacing: 8
                    Item { id: slot; objectName: "conversationEyesSlot"; Layout.preferredWidth: 48; Layout.preferredHeight: 34 }
                    Text {
                        Layout.leftMargin: 6; Layout.fillWidth: true; Layout.minimumWidth: 0
                        text: agent.plannerPage === "usb" ? "" : agent.plannerPage === "agenda" ? "Agenda" : agent.plannerPage === "shelf" ? "Arquivos" : agent.plannerPage === "recorder" ? "Gravador" : agent.plannerPage === "eq" ? "Equalizador" : agent.mediaPage ? "Mídia" : agent.timerPage ? "Temporizadores" : luma.conversationTitle; textFormat: Text.PlainText; elide: Text.ElideRight
                        color: IslandPalette.ink; font.family: luma.fontFamily
                        font.pixelSize: 16; font.weight: Font.DemiBold
                    }
                }
                IslandTimers {
                    objectName: "islandTimerPanel"; compact: true
                    Layout.fillWidth: true; Layout.fillHeight: true; Layout.minimumHeight: 0
                    visible: agent.timerPage
                }
                ListView {
                    id: history; visible: !agent.plannerPage && !agent.timerPage && !agent.mediaPage; objectName: "syntheticConversation"
                    Layout.fillWidth: true; Layout.fillHeight: true; Layout.minimumHeight: 0
                    spacing: 10; clip: true
                    model: agent.conversationLoaded ? lumaChat.entries : []
                    onCountChanged: Qt.callLater(positionViewAtEnd)
                    boundsBehavior: Flickable.StopAtBounds
                    delegate: Column {
                        required property var modelData
                        width: ListView.view.width
                        spacing: 4
                        Text {
                            width: parent.width
                            text: modelData.name; textFormat: Text.PlainText
                            color: IslandPalette.muted; font.family: luma.fontFamily; font.pixelSize: 12
                        }
                        Text {
                            width: parent.width
                            text: modelData.html; textFormat: Text.RichText; wrapMode: Text.Wrap
                            color: IslandPalette.ink; font.family: luma.fontFamily; font.pixelSize: 15
                        }
                    }
                }
                Text {
                    objectName: "chatStatus"
                    visible: lumaChat.enabled && !agent.plannerPage && !agent.timerPage && !agent.mediaPage
                    Layout.fillWidth: true
                    text: lumaChat.label
                    textFormat: Text.PlainText; elide: Text.ElideRight
                    color: IslandPalette.muted; font.family: luma.fontFamily; font.pixelSize: 11
                }
                Item { Layout.fillHeight: true; visible: agent.mediaPage || !!agent.plannerPage }
                Rectangle {
                    id: composer; visible: !agent.plannerPage && !agent.timerPage && !agent.mediaPage; objectName: "messageComposer"
                    readonly property real verticalPadding: 4
                    readonly property real editorLimit: Math.max(32, Math.min(224, Math.floor(agent.standardIslandHeight * 0.38)))
                    readonly property real naturalEditorHeight: entry.contentHeight + entry.topPadding + entry.bottomPadding
                    Layout.fillWidth: true
                    Layout.maximumWidth: 500
                    Layout.alignment: Qt.AlignHCenter
                    Layout.minimumHeight: implicitHeight; Layout.maximumHeight: implicitHeight
                    implicitHeight: Math.max(32, Math.min(editorLimit, naturalEditorHeight)) + 2 * verticalPadding
                    radius: Math.min(24, height / 2)
                    color: IslandPalette.field
                    border.width: entry.activeFocus ? 1 : 0
                    border.color: IslandPalette.divider
                    RowLayout {
                        anchors.fill: parent; anchors.leftMargin: 6; anchors.rightMargin: 6
                        anchors.topMargin: composer.verticalPadding; anchors.bottomMargin: composer.verticalPadding
                        spacing: 3
                        Flickable {
                            id: editor; objectName: "messageEditorViewport"
                            Layout.fillWidth: true; Layout.fillHeight: true; Layout.minimumWidth: 0; clip: true
                            boundsBehavior: Flickable.StopAtBounds; flickableDirection: Flickable.VerticalFlick
                            interactive: contentHeight > height
                            contentWidth: width; contentHeight: composer.naturalEditorHeight
                            function ensureCursorVisible() {
                                const cursor = entry.cursorRectangle;
                                const maxY = Math.max(0, contentHeight-height);
                                let y = contentY;
                                if (cursor.y < y + 3) y = cursor.y - 3;
                                else if (cursor.y + cursor.height + 3 > y + height) y = cursor.y + cursor.height + 3 - height;
                                contentY = Math.max(0, Math.min(maxY, y));
                            }
                            onHeightChanged: Qt.callLater(ensureCursorVisible)
                            onContentHeightChanged: Qt.callLater(ensureCursorVisible)
                            ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded; width: 8 }
                            TextArea {
                                id: entry; objectName: "messageEntry"
                                width: editor.width; height: Math.max(editor.height, composer.naturalEditorHeight)
                                placeholderText: lumaChat.enabled ? "Mensagem" : "Rascunho local"
                                placeholderTextColor: IslandPalette.muted
                                Accessible.name: "Rascunho local, sem envio"
                                color: IslandPalette.ink; font.family: luma.fontFamily; font.pixelSize: 15
                                selectionColor: tokens.selection; wrapMode: TextEdit.Wrap
                                textFormat: TextEdit.PlainText; background: Item {}
                                padding: 0; topPadding: 5; bottomPadding: 5; leftPadding: 4; rightPadding: 10
                                selectByMouse: true; persistentSelection: true
                                onCursorRectangleChanged: if (activeFocus) Qt.callLater(editor.ensureCursorVisible)
                                Keys.onEscapePressed: agent.setExpanded(false)
                                Keys.onPressed: function(e) {
                                    if (lumaChat.enabled && (e.key === Qt.Key_Return || e.key === Qt.Key_Enter) && !(e.modifiers & Qt.ShiftModifier)) {
                                        agent.sendDraft()
                                        e.accepted = true
                                    }
                                }
                            }
                        }
                        Button {
                            visible: lumaChat.enabled
                            id: chatAction
                            objectName: "chatAction"
                            implicitHeight: 32
                            leftPadding: 11
                            rightPadding: 11
                            hoverEnabled: true
                            Accessible.name: text
                            contentItem: Text {
                                text: chatAction.text
                                font.family: luma.fontFamily
                                font.pixelSize: 13
                                color: !chatAction.enabled ? IslandPalette.muted
                                     : chatAction.pendingLabel ? IslandPalette.danger : IslandPalette.ink
                                verticalAlignment: Text.AlignVCenter
                                horizontalAlignment: Text.AlignHCenter
                            }
                            property bool pendingLabel: lumaChat.pending && !lumaChat.cancelling
                            background: Rectangle {
                                objectName: "chatActionSurface"
                                radius: height / 2
                                color: chatAction.down ? IslandPalette.pressed
                                     : chatAction.hovered && chatAction.enabled ? IslandPalette.hover : IslandPalette.selected
                                border.width: chatAction.visualFocus ? 2 : 1
                                border.color: chatAction.visualFocus ? IslandPalette.focus : IslandPalette.divider
                            }
                            text: lumaChat.cancelling ? "Cancelando..." : lumaChat.pending ? "Cancelar" : "Enviar"
                            enabled: !lumaChat.cancelling && (lumaChat.pending || entry.text.trim().length > 0)
                            onClicked: if (lumaChat.pending) lumaChat.cancel(); else agent.sendDraft()
                        }
                    }
                }
            }
        }
    }
    Row {
        id: mediaHeader; objectName: "islandMediaToolbar"
        z: 7
        x: surface.x + agent.adaptiveHeader
        y: surface.y + 12 + (1-agent.mediaFade)*5
        spacing: 6
        visible: agent.mediaPage && !agent.mixerOpen && agent.mediaFade>.001
        opacity: agent.mediaFade
        enabled: agent.routeInteractive && agent.mediaFade>=.95
        IslandActionButton {
            id: mediaLyricsControl; objectName: "islandToggleLyrics"
            symbol: "lyrics"; label: "Letra sincronizada"; highlighted: agent.lyricsPanelOpen
            visible: agent.monitorWidth >= 520
            enabled: agent.hasMedia
            onClicked: agent.goTo(agent.lyricsPanelOpen ? "media" : "lyrics")
        }
        IslandActionButton {
            symbol: "timer"; label: "Temporizadores"; objectName: "mediaOpenTimers"; visible: agent.mediaToolbarWidth>=398
            onClicked: agent.showTimers()
        }
        IslandActionButton {
            symbol: "audio"; label: "Mixer"; objectName: "mediaHeaderMixer"
            visible: luma.mixer.available && agent.mediaToolbarWidth>=556
            opacity: agent.auxiliaryToolbarInk
            enabled: agent.auxiliaryToolbarInk>.96
            onClicked: agent.showMixer()
        }
        IslandActionButton {
            symbol: "chat"; label: "Conversa"; objectName: "mediaHeaderChat"
            visible: agent.mediaToolbarWidth>=556
            opacity: agent.auxiliaryToolbarInk
            enabled: agent.auxiliaryToolbarInk>.96
            onClicked: agent.showConversation()
        }
        IslandActionButton { symbol: "controls"; label: "Equalizador"; onClicked: agent.showPlanner("eq") }
        IslandActionButton { symbol: "collapse"; label: "Recolher atividades"; onClicked: agent.setExpanded(false) }
    }
    IslandSurface {
        id: library
        objectName: "islandSpotifyCompanion"
        z: 10
        readonly property real reveal: agent.libraryReveal
        // The cover stays alive while the window and its content move. On return
        // target its current slot, not the old compact coordinates from the click.
        readonly property rect liveAnchor: {
            const cover = agent.libraryCover
            if (!cover) return Qt.rect(surface.x+agent.libraryStart.x,surface.y+agent.libraryStart.y,agent.libraryStart.width,agent.libraryStart.height)
            return Qt.rect(surface.x+cover.x,surface.y+cover.y,cover.width,cover.height)
        }
        readonly property real startX: liveAnchor.x
        readonly property real startY: liveAnchor.y
        x: IslandMotion.mix(startX,surface.x-agent.libraryGap-agent.libraryW,reveal)
        y: IslandMotion.mix(startY,10,reveal)
        width: IslandMotion.mix(liveAnchor.width,agent.libraryW,reveal)
        height: IslandMotion.mix(liveAnchor.height,agent.libraryH,reveal)
        radius: IslandMotion.mix(12,34,reveal)
        visible: reveal > .001
        readonly property bool gpu: GraphicsInfo.api !== GraphicsInfo.Software && GraphicsInfo.api !== GraphicsInfo.Unknown
        readonly property bool artInFlight: !luma.reducedMotion && !!agent.libraryArt && reveal>.001 && reveal<.88
        readonly property real flightDarkness: mathEase(.12,.83,reveal)
        function mathEase(lo,hi,x) { const t=Math.max(0,Math.min(1,(x-lo)/(hi-lo)));return t*t*(3-2*t) }
        Image {
            id: flightCover
            visible:false
            width: 248; height:248
            source: library.gpu ? agent.libraryArt : ""
            sourceSize: Qt.size(248,248)
            asynchronous: false
        }
        ShaderEffect {
            anchors.fill: parent
            visible: library.artInFlight && library.gpu && flightCover.status===Image.Ready && darkness < .999
            property var source: flightCover
            property size viewportSize: Qt.size(width,height)
            property real cornerRadius: library.radius
            property real softness: 7.0 * Math.sin(Math.PI * library.mathEase(0,.94,library.reveal))
            property real darkness: library.flightDarkness
            property color backgroundTone: "#0d0f14"
            fragmentShader: "shaders/SpotifyCoverTransition.frag.qsb"
        }
        Artwork {
            anchors.fill: parent
            radius: library.radius
            source: !library.gpu ? agent.libraryArt : ""
            visible: library.artInFlight && !library.gpu && library.reveal < .68
            opacity: 1-library.mathEase(.08,.68,library.reveal)
        }
        Item {
            anchors.fill: parent
            anchors.margins: 20
            visible: opacity>.01
            opacity: Math.max(0,Math.min(1,(library.reveal-.54)/.46))
            enabled: agent.libraryOpen && library.reveal>.93
            Column {
                anchors.left: parent.left; anchors.right: parent.right; anchors.top: parent.top
                spacing: 12
                Text { text: "Spotify"; color: IslandPalette.ink; font.family: luma.fontFamily; font.pixelSize: 17; font.weight: Font.DemiBold }
                Text { text: "Playlists"; color: IslandPalette.ink; font.family: luma.fontFamily; font.pixelSize: 25; font.weight: Font.DemiBold }
                Text {
                    width: parent.width; text: "A biblioteca da sua conta ainda não está conectada à Luma neste PC."
                    color: IslandPalette.muted; font.family: luma.fontFamily; font.pixelSize: 13; wrapMode: Text.WordWrap
                }
                IslandPill {
                    id: spotifyOpen
                    objectName: "openSpotifyExternal"
                    text: "Abrir Spotify"
                    onClicked: Qt.openUrlExternally("https://open.spotify.com/")
                }
            }
            IslandActionButton {
                objectName: "closeSpotifyCompanion"
                anchors.right: parent.right; anchors.top: parent.top
                symbol: "close"; label: "Fechar playlists"; onClicked: agent.closeLibrary()
            }
        }
    }
    Component.onCompleted: face.forceActiveFocus()
}
