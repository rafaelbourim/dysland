import QtQuick
ShaderEffect {
    id: soften
    required property var source
    // One inexpensive, symmetric pass in logical pixels for both surfaces.
    property real radiusDip: 2.0
    readonly property vector2d sampleStep: Qt.vector2d(radiusDip / Math.max(1,width), radiusDip / Math.max(1,height))
    supportsAtlasTextures: false
    fragmentShader: Qt.resolvedUrl("RBSoften.frag.qsb")
}

