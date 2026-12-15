import QtQuick
import QtQuick.Controls
import QtQuick.Window
Button {
 id:control
 property string kind:"calendar"
 property string label:""
 readonly property var paths:({calendar:'<rect x="4" y="5" width="16" height="15" rx="3"/><path d="M8 3v4M16 3v4M4 10h16M8 14h2M14 14h2"/>',search:'<circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 5 5"/>',refresh:'<path d="M20 7v5h-5M4 17v-5h5M5.2 8a7.5 7.5 0 0 1 12.4-3L20 8M4 16l2.4 3A7.5 7.5 0 0 0 19 16"/>',add:'<path d="M12 5v14M5 12h14"/>',previous:'<path d="m14 6-6 6 6 6"/>',next:'<path d="m10 6 6 6-6 6"/>'})
 implicitWidth:32;implicitHeight:32;padding:0;hoverEnabled:true;background:null
 Accessible.name:label;ToolTip.visible:hovered;ToolTip.text:label
 scale:down?.9:hovered?1.05:1
 Behavior on scale{enabled:!luma.reducedMotion;NumberAnimation{duration:250;easing.type:Easing.OutBack;easing.overshoot:.6}}
 contentItem:Item{Image{
  anchors.centerIn:parent;width:17;height:17;sourceSize.width:width*Screen.devicePixelRatio;sourceSize.height:height*Screen.devicePixelRatio
  source:'data:image/svg+xml;utf8,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="'+(control.enabled?'#bdcbd6':'#53616c')+'" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">'+control.paths[control.kind]+'</svg>')
 }}
}
