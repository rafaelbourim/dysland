import QtQuick
import Dysland.Glass 1.0
Item {
    id: layer
    required property Item targetItem
    property alias validBackdrop: sampler.validBackdrop
    property alias sampleWidth: sampler.sampleWidth
    property alias sampleHeight: sampler.sampleHeight
    property alias originX: sampler.originX
    property alias originY: sampler.originY
    property alias softness: soft.radiusDip
    readonly property var texture: GraphicsInfo.api === GraphicsInfo.Software ? raw : filtered
    width: 1; height: 1
    DesktopBackdrop {
        id: sampler
        targetItem: layer.targetItem
        width: sampleWidth; height: sampleHeight
    }
    ShaderEffectSource {
        id: raw
        sourceItem: sampler
        hideSource: true
        live: true
        width: 0; height: 0
        smooth: true
        mipmap: false
    }
    RBSoften {
        id: soft
        source: raw
        width: sampler.sampleWidth; height: sampler.sampleHeight
    }
    ShaderEffectSource {
        id: filtered
        sourceItem: soft
        hideSource: true
        live: true
        width: 0; height: 0
        smooth: true
        mipmap: false
    }
}


