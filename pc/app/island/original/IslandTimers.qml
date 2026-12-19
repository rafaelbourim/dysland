import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
Rectangle {
 id: panel; color: "transparent"; radius: 24
 property bool compact:false
 signal closed()
 property var timerRows:luma.controlSystem.timers
 ListModel { id:stableTimers }
 function syncTimers() {
  for(let i=0;i<timerRows.length;i++) {
   let found=i
   while(found<stableTimers.count && stableTimers.get(found).timerId!==timerRows[i].id) found++
   let row=Object.assign({},timerRows[i],{timerId:timerRows[i].id}); delete row.id
   if(found===stableTimers.count) stableTimers.insert(i,row)
   else { if(found!==i)stableTimers.move(found,i,1);stableTimers.set(i,row) }
  }
  if(stableTimers.count>timerRows.length)stableTimers.remove(timerRows.length,stableTimers.count-timerRows.length)
 }
 onTimerRowsChanged:syncTimers()
 Component.onCompleted:syncTimers()
 ColumnLayout {
  anchors.fill: parent; anchors.margins: panel.compact?8:14; spacing: 8
  RowLayout {
   visible:!panel.compact
   Layout.fillWidth: true
   Item { Layout.preferredWidth: 170 }
   Text { font.family:luma.fontFamily; text: "Temporizadores"; color: "#f2f6ff"; font.pixelSize: 17; Layout.fillWidth: true }
   IslandActionButton { symbol:"back"; label:"Voltar"; onClicked: panel.closed() }
  }
  RowLayout {
   Layout.fillWidth: true
   SpinBox { id: minutes; objectName: "timerMinutes"; font.family:luma.fontFamily; from: 1; to: 1440; value: 25; editable: true; palette.base:"#152333"; palette.text:"#e6efff"; palette.button:"#1b2c41"; palette.buttonText:"#e6efff"; Layout.preferredWidth: 110; Layout.minimumWidth: 64; Layout.fillWidth: true; Layout.maximumWidth: 140; Accessible.name: "Duração em minutos"
    background:null
    up.indicator:Rectangle { x:parent.width-width; y:0; width:26; height:parent.height; radius:13; color:"transparent"; Text { anchors.centerIn:parent; text:"+"; color:"#d8e8ff"; font.pixelSize:15 } }
    down.indicator:Rectangle { x:0; y:0; width:26; height:parent.height; radius:13; color:"transparent"; Text { anchors.centerIn:parent; text:"−"; color:"#d8e8ff"; font.pixelSize:15 } }
   }
   Text { font.family:luma.fontFamily; text: "min"; color: "#c3d4e9" }
   IslandActionButton { id:sound; objectName:"timerSound"; visible:luma.controlSystem.soundAvailable; property bool soundEnabled:false; symbol:soundEnabled?"audio":"mute"; label:soundEnabled?"Desativar aviso sonoro":"Ativar aviso sonoro"; onClicked:soundEnabled=!soundEnabled }

   IslandActionButton { objectName:"timerAdd"; symbol:"add"; label:"Adicionar temporizador"; onClicked: luma.controlSystem.addTimer(minutes.value*60,"Temporizador",false,sound.soundEnabled) }
   IslandActionButton { objectName:"timerFocus"; symbol:"focus"; label:"Iniciar ciclo de foco de 25 minutos"; onClicked: luma.controlSystem.addTimer(1500,"Foco",true,sound.soundEnabled) }
  }
  ListView {
   Layout.fillWidth: true; Layout.fillHeight: true; clip: true; spacing: 5
   objectName: "timerList"; model: stableTimers
   delegate: RowLayout {
    required property var model
    readonly property var modelData:model
    width: ListView.view.width; height: 38; spacing: 4
    Text { font.family:luma.fontFamily; Layout.fillWidth: true; color: "#e4efff"; elide: Text.ElideRight; text: modelData.label+" · "+(modelData.state==="done"?"Concluído":Math.floor(modelData.remaining/60)+":"+String(modelData.remaining%60).padStart(2,"0")+(modelData.state==="paused"?" · Pausado":""))+(modelData.finishAt>0?" · Até "+Qt.formatDateTime(new Date(modelData.finishAt*1000),"hh:mm"):"") }
    IslandActionButton { objectName:"timerSelect"; symbol:modelData.timerId === luma.controlSystem.currentTimer.id ? "starFilled" : "star"; label:"Destacar temporizador"; onClicked: luma.controlSystem.timerAction(modelData.timerId,"select") }
    IslandActionButton { objectName:"timerPause"; visible: modelData.state!=="done"; symbol:modelData.state==="paused"?"play":"pause"; label:modelData.state==="paused"?"Retomar":"Pausar"; onClicked:luma.controlSystem.timerAction(modelData.timerId,modelData.state==="paused"?"resume":"pause") }
    IslandActionButton { objectName:"timerNext"; visible: modelData.state==="done"&&modelData.focus; symbol:"chevron"; label:"Iniciar próxima etapa de foco"; onClicked:luma.controlSystem.timerAction(modelData.timerId,"next") }
    IslandActionButton { objectName:"timerRemove"; symbol:"close"; label:modelData.state==="done"?"Dispensar":"Cancelar temporizador"; onClicked:luma.controlSystem.timerAction(modelData.timerId,"remove") }
   }
   ScrollBar.vertical: ScrollBar {}
  }
  Text { font.family:luma.fontFamily; Layout.fillWidth: true; text: luma.controlSystem.message; color: "#c3d4e9"; wrapMode: Text.Wrap; font.pixelSize: 11 }
 }
}
