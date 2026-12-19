import QtQuick
Image {
    id: icon
    property string name: "controls"
    property color ink: "#f3f4f7"
    readonly property var names: ["apps","atlas","newChat","attachment","arrowUp","stop","refresh","microphone","microphoneMuted","decision","lyrics","lock","unlock","expandConversation","dockConversation","collapse","down","record","wifi","network","bluetooth","sharing","moon","display","screenOff","windows","dark","brightness","audio","mute","calculator","files","folder","previewEye","openFile","star","starFilled","file","list","timer","videoCapture","capture","controls","shuffle","play","pause","previous","next","music","lesson","back","chevron","add","copy","send","shelf","focus","check","chat","search","sidebar","relations","history","minus","edit","preview","more","close","calendar","tablet"]
    readonly property string iconName: names.indexOf(name)>=0 ? name : "controls"
    readonly property string tone: (ink.r+ink.g+ink.b)/3 < .72 ? "muted" : "ink"
    fillMode: Image.PreserveAspectFit
    sourceSize: Qt.size(Math.max(1,width*2),Math.max(1,height*2))
    source: Qt.resolvedUrl("symbols/"+iconName+"-"+tone+".svg")
}
