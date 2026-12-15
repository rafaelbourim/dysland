import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
ColumnLayout {
 id:field
 property string label:""
 property alias text:input.text
 property alias placeholder:input.placeholderText
 signal edited(string value)
 spacing:4
 Text{text:field.label;color:"#8b9aa9";font.pixelSize:11}
 TextField {
  id:input;Layout.fillWidth:true;Layout.preferredHeight:35
  color:"#edf1f5";font.pixelSize:13;selectByMouse:true
  placeholderTextColor:"#65727e";padding:8
  background:Rectangle{color:input.activeFocus?"#172027":"#101418";radius:9}
  onTextEdited:field.edited(text)
 }
}
