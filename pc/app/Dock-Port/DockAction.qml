import QtQuick
import QtQuick.Templates as T
// No mouse selection fill. Keyboard focus is a short marker, never a frame.
T.AbstractButton {
 id:button
 signal contextRequested()
 property color focusIndicatorColor: "#cce1f7ff"
 MouseArea {anchors.fill:parent;acceptedButtons:Qt.RightButton;onPressed:function(mouse){mouse.accepted=true;button.contextRequested()}}
 focusPolicy:Qt.StrongFocus
 activeFocusOnTab:true
 hoverEnabled:true
 Accessible.role:Accessible.Button
 background:Rectangle {
  objectName:"keyboardFocusMarker"
  width:12;height:2;radius:1
  x:(button.width-width)/2;y:0
  color:button.focusIndicatorColor
  visible:button.visualFocus
 }
}
