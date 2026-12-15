import QtQuick
import QtQuick.Controls
import Luma.Media 1.0
import "IslandPalette.js" as IslandPalette

// One live set of visual elements traverses between compact and expanded slots.
// No snapshots or duplicate fading artwork, and playback never waits for motion.
Item {
    id: player
    property var media: ({})
    property Item destinations
    property real progress: 0
    property bool followsIslandMotion: false
    property real compactWidth: 420
    property real compactCaptionOpacity: 1
    property real voiceInset: 12
    property bool compactMinimalControls: false
    property bool commandBusy: false
    property bool readOnly: false
    property string uiFont: "Inter Variable"
    property bool playlistAvailable: false
    property real artworkOpacity: 1
    function focusPlaylistButton() { if (coverButton.visible) coverButton.forceActiveFocus() }
    signal playlistRequested(Item artwork)
    signal commandRequested(string action)
    readonly property real compactLeft: (width-compactWidth)/2
    readonly property real compactArtworkX: compactLeft + 12
    readonly property real compactArtworkSize: 28
    readonly property real compactControlsX: compactLeft+compactWidth-106-voiceInset
    readonly property bool settleLayout: progress === 1 && !followsIslandMotion && !luma.reducedMotion
    function mix(a,b) { return a+(b-a)*progress }
    function slot(item) {
        if (!item) return Qt.rect(0,0,1,1)
        // mapToItem alone is not reactive to ancestor layout positions.
        let node=item;let dependency=0
        while(node&&node!==player.parent){dependency+=node.x+node.y+node.width+node.height+node.scale;node=node.parent}
        const point=item.mapToItem(player,0,0)
        const end=item.mapToItem(player,item.width,item.height)
        return Qt.rect(point.x,point.y,end.x-point.x,end.y-point.y)
    }
    readonly property rect artworkSlot: slot(destinations?destinations.sharedArtworkAnchor:null)
    readonly property rect titleSlot: slot(destinations?destinations.sharedTitleAnchor:null)
    readonly property rect artistSlot: slot(destinations?destinations.sharedArtistAnchor:null)
    readonly property var transportSlots: [slot(destinations?destinations.sharedPreviousAnchor:null),slot(destinations?destinations.sharedToggleAnchor:null),slot(destinations?destinations.sharedNextAnchor:null)]
    Rectangle {
        id: nowPlayingCover
        property bool artworkReady: cover.ready
        objectName:"sharedMediaArtwork"
        Behavior on x{enabled:player.settleLayout;SmoothedAnimation{duration:100;velocity:-1}}
        Behavior on y{enabled:player.settleLayout;SmoothedAnimation{duration:100;velocity:-1}}
        opacity: player.artworkOpacity*player.mix(player.compactCaptionOpacity, 1)
        x: player.mix(player.compactArtworkX, player.artworkSlot.x)
        y: player.mix(8, player.artworkSlot.y)
        width: player.mix(player.compactArtworkSize, player.artworkSlot.width)
        height: player.mix(player.compactArtworkSize, player.artworkSlot.height)
        radius: player.mix(8, 16)
        color: IslandPalette.field
        Artwork {
            id: cover; objectName: "islandMediaCoverImage"
            anchors.fill: parent; radius: nowPlayingCover.radius
            source: player.media.coverData || ""
        }
        ControlSymbol{anchors.centerIn:parent;visible:!cover.ready;width:parent.width*.42;height:width;name:"music";ink:"#cce6ff"}
        Button {
            id: coverButton
            objectName: "mediaCoverPlaylists"
            anchors.fill: parent
            visible: player.playlistAvailable && parent.opacity > .6
            background: Rectangle {
                radius: parent.parent.radius
                color: parent.down ? "#36000000" : parent.hovered ? "#26ffffff" : "transparent"
                border.width: parent.visualFocus ? 1 : 0
                border.color: IslandPalette.focus
            }
            contentItem: Item {}
            Accessible.name: "Abrir ou fechar playlists do Spotify"
            ToolTip.visible: hovered; ToolTip.delay: 500; ToolTip.text: Accessible.name
            onClicked: player.playlistRequested(nowPlayingCover)
        }
    }
    Text {
        objectName:"sharedMediaTitle"
        Behavior on x{enabled:player.settleLayout;SmoothedAnimation{duration:100;velocity:-1}}
        Behavior on y{enabled:player.settleLayout;SmoothedAnimation{duration:100;velocity:-1}}
        opacity: player.mix(player.compactCaptionOpacity, 1)
        x:player.mix(player.compactArtworkX + player.compactArtworkSize + 7,player.titleSlot.x);y:player.mix(14,player.titleSlot.y)
        width:Math.max(1,player.mix(Math.min(124,(player.width-64)/2-player.compactArtworkX-player.compactArtworkSize-12),player.titleSlot.width));height:Math.max(16,player.mix(16,player.titleSlot.height))
        text:player.media.title||"";textFormat:Text.PlainText;color:IslandPalette.ink;font.family:player.uiFont
        font.pixelSize:player.mix(11,16);font.weight:Font.DemiBold
        wrapMode:player.progress>.8?Text.Wrap:Text.NoWrap;maximumLineCount:2;elide:Text.ElideRight
        verticalAlignment:Text.AlignVCenter
    }
    Text {
        objectName:"sharedMediaArtist"
        Behavior on x{enabled:player.settleLayout;SmoothedAnimation{duration:100;velocity:-1}}
        Behavior on y{enabled:player.settleLayout;SmoothedAnimation{duration:100;velocity:-1}}
        x:player.artistSlot.x;y:player.artistSlot.y+8*(1-player.progress)
        width:Math.max(1,player.artistSlot.width);height:player.artistSlot.height
        opacity:Math.max(0,Math.min(1,(player.progress-.55)/.45))
        text:player.media.artist||"";textFormat:Text.PlainText;color:IslandPalette.muted;font.family:player.uiFont;font.pixelSize:12;elide:Text.ElideRight
    }
    Repeater {
        model:["previous","play_pause","next"]
        Button {
            id:control
            required property int index
            required property string modelData
            readonly property rect targetSlot:player.transportSlots[index]
            objectName:"sharedMedia_"+modelData
            Behavior on x{enabled:player.settleLayout;SmoothedAnimation{duration:100;velocity:-1}}
            Behavior on y{enabled:player.settleLayout;SmoothedAnimation{duration:100;velocity:-1}}
            x:player.mix(player.compactControlsX+index*36,targetSlot.x)
            y:player.mix(4,targetSlot.y)
            width:player.mix(34,targetSlot.width);height:player.mix(36,targetSlot.height)
            readonly property real slotInk: !player.compactMinimalControls || index===1 ? 1 : Math.max(0,Math.min(1,(player.progress-.15)/.38))
            visible: !player.readOnly && slotInk>.001
            padding:0;opacity:slotInk*(player.commandBusy ? .80 : enabled ? 1 : .42)
            enabled:slotInk>.9&&!player.commandBusy&&(modelData==="previous"?!!player.media.canPrevious:modelData==="next"?!!player.media.canNext:!!player.media.canPlayPause)
            property real visualPressScale:down&&!luma.reducedMotion?.94:1
            Behavior on visualPressScale{enabled:!luma.reducedMotion;NumberAnimation{duration:150;easing.type:Easing.OutCubic}}
            background:Rectangle{
                scale:control.visualPressScale;radius:height/2
                color:control.down?IslandPalette.pressed:control.hovered?IslandPalette.hover:"transparent"
                Behavior on color{enabled:!luma.reducedMotion;ColorAnimation{duration:125}}
                border.width:control.visualFocus?1:0;border.color:IslandPalette.focus
            }
            contentItem:Item {
                scale:control.visualPressScale
                ControlSymbol {
                    anchors.centerIn:parent;width:player.mix(18,26);height:width
                    name:control.modelData==="play_pause"?"play":control.modelData;ink:"#f5f8ff"
                    opacity:control.modelData==="play_pause" && player.media.playing ? 0 : 1
                    Behavior on opacity { enabled: !luma.reducedMotion; NumberAnimation { duration: 115 } }
                }
                ControlSymbol {
                    visible:control.modelData==="play_pause"
                    anchors.centerIn:parent;width:player.mix(18,26);height:width
                    name:"pause";ink:"#f5f8ff";opacity:player.media.playing ? 1 : 0
                    Behavior on opacity { enabled: !luma.reducedMotion; NumberAnimation { duration: 115 } }
                }
            }
            Accessible.name:modelData==="previous"?"Faixa anterior":modelData==="next"?"Próxima faixa":player.media.playing?"Pausar":"Reproduzir"
            ToolTip.visible: hovered; ToolTip.delay: 500; ToolTip.text: Accessible.name
            onClicked:player.commandRequested(modelData)
        }
    }
}
