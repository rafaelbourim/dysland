import QtQuick
import QtQuick.Shapes
Item {
 id:root
 property bool liquid:false
 property bool lightAppearance:false
 // Windows has no verified live Linux lens here. Keep a restrained translucent plate.
 Rectangle {
  visible:!root.liquid
  anchors.fill:parent
  radius:Math.min(24,root.height/2)
  antialiasing:true
  objectName:"dockPlateFill"
  color:root.lightAppearance ? "#d9eef2f7" : "#c2151924"
  border.width:1
  border.color:root.lightAppearance ? "#b8ffffff" : "#33dfe9ff"
 }
}
