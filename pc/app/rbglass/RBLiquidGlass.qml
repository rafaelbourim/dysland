import QtQuick
import QtQuick.Window
ShaderEffect {
    id: glass
    required property var source
    required property real stageWidth
    required property real stageHeight
    required property real sampleX
    required property real sampleY
    property real corner: 28
    property real strength: 0.55
    // These uniforms use the same DIP scene geometry as the upstream demo.
    readonly property vector2d viewport: Qt.vector2d(Math.max(1,width*Screen.devicePixelRatio), Math.max(1,height*Screen.devicePixelRatio))
    readonly property vector2d lens: Qt.vector2d(Math.max(1,width),Math.max(1,height))
    readonly property vector2d stage: Qt.vector2d(Math.max(1,stageWidth),Math.max(1,stageHeight))
    readonly property vector2d offset: Qt.vector2d(sampleX,sampleY)
    readonly property real radius: Math.max(0,Math.min(corner,width/2,height/2))
    readonly property real bezel: 36
    readonly property real bend: 63*Math.min(1,Math.max(0,strength))
    readonly property real magnify: 1+.22*Math.min(1,Math.max(0,strength))
    readonly property real spectrum: .034
    visible: !!source && width>0 && height>0 && strength>0 && GraphicsInfo.api !== GraphicsInfo.Software
    supportsAtlasTextures: false
    fragmentShader: Qt.resolvedUrl("RBLiquidGlass.frag.qsb")
}

