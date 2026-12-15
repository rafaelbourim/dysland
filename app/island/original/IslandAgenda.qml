import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "IslandMotion.js" as IslandMotion
Item {
 id:panel;objectName:"islandAgenda"
 property var source:null
 property bool opened:true
 onOpenedChanged:if(opened)Qt.callLater(initialScroll)
 signal closed()
 property string fileEvent:""
 property string contextEvent:""
 property bool pickingFile:!!fileEvent
 property real pickerReveal:pickingFile?1:0
 Behavior on pickerReveal{enabled:!luma.reducedMotion;NumberAnimation{duration:620;easing.type:Easing.OutBack;easing.overshoot:.28}}
 function eventMenu(key,item,x,y){contextEvent=key;let pos=item.mapToItem(panel,x,y);eventMenuPopup.x=Math.max(0,Math.min(panel.width-eventMenuPopup.width,pos.x));eventMenuPopup.y=Math.max(0,Math.min(panel.height-eventMenuPopup.height,pos.y));eventMenuPopup.open()}
 Popup {
  id:eventMenuPopup;width:220;height:128;parent:panel;padding:10;closePolicy:Popup.CloseOnEscape|Popup.CloseOnPressOutside
  background:Rectangle{color:"#090c10";radius:16}
  Column{anchors.fill:parent;spacing:2
   Action{objectName:"agendaLinkMenu";text:"Escolher arquivo…";onClicked:{panel.calendarOpen=false;panel.fileEvent=panel.contextEvent;eventMenuPopup.close()}}
   Action{text:"Detalhes da aula";onClicked:{eventMenuPopup.close();source.showEvent(panel.contextEvent)}}
   Action{text:"Remover vínculo";enabled:!!(source&&source.linkedName(panel.contextEvent));onClicked:{source.linkFile(panel.contextEvent,"");eventMenuPopup.close()}}
  }
 }

 readonly property string page:source?source.page:"grid"
 property real rangeStart:0
 property real rangeEnd:60
 property bool hasTimed:false
 property string rangeKey:""
 property real hourPixels:Math.max(28,Math.min(56,timeline.height/Math.max(1,(rangeEnd-rangeStart)/60)))
 function updateRange(reset){
  if(!source||page!=="grid")return
  let starts=[],ends=[]
  for(let d of source.days)for(let e of d.events){starts.push(e.fromMinute);ends.push(e.toMinute)}
  let minute=rangeStart+timeline.contentY/hourPixels*60
  hasTimed=starts.length>0
  rangeStart=hasTimed?Math.max(0,Math.floor((Math.min(...starts)-15)/15)*15):0
  rangeEnd=hasTimed?Math.min(1440,Math.ceil((Math.max(...ends)+15)/15)*15):60
  Qt.callLater(function(){let target=reset&&starts.length?Math.min(...starts):minute;timeline.contentY=Math.max(0,Math.min(Math.max(0,timeline.contentHeight-timeline.height),(target-rangeStart)/60*hourPixels))})
 }
 onVisibleChanged:if(visible)Qt.callLater(function(){panel.updateRange(true)})
 property bool calendarOpen:false
 property bool searchOpen:false
 property string transitionKey:""
 property real viewReveal:1
 property string lastDate:""
 property real dayDirection:1
 property real dayReveal:1
 property real calendarReveal:calendarOpen?1:0
 readonly property real preferredHeight: {
  if(pickingFile)return 480
  if(page!=="grid")return page==="detail"?440:560
  let ds=source?source.days:[], events=[]
  for(let d of ds)for(let e of d.events)events.push(e)
  let all=Math.min(92,Math.max(0,...ds.map(d=>d.allDay.length))*25)
  let span=events.length?Math.max(...events.map(e=>e.toMinute))-Math.min(...events.map(e=>e.fromMinute))+30:0
  return Math.min(source&&source.mode==="week"?620:560,Math.max(calendarOpen?480:270,210+all+Math.max(60,span/60*52)))
 }
 Behavior on calendarReveal {enabled:!luma.reducedMotion;NumberAnimation{duration:520;easing.type:Easing.OutBack;easing.overshoot:.55}}
 NumberAnimation{id:dayMotion;target:panel;property:"dayReveal";to:1;duration:720;easing.type:Easing.OutBack;easing.overshoot:.38}
 function syncTransition(){
  if(!source)return
  let key=source.mode+"|"+source.page+"|"+source.selectedDate
  let dateChanged=lastDate&&lastDate!==source.selectedDate&&source.page==="grid"
  if(dateChanged&&!luma.reducedMotion){dayDirection=source.selectedDate>lastDate?1:-1;dayMotion.stop();dayReveal=0;dayMotion.start()}
  lastDate=source.selectedDate
  if(source.mode!=="day")calendarOpen=false
  if(transitionKey&&transitionKey!==key&&!dateChanged&&!luma.reducedMotion){viewMotion.stop();viewReveal=0;viewMotion.start()}
  transitionKey=key
  let rk=source.mode+"|"+source.selectedDate
  let reset=rangeKey!==rk||!hasTimed;rangeKey=rk;updateRange(reset)
 }
 NumberAnimation{id:viewMotion;target:panel;property:"viewReveal";to:1;duration:620;easing.type:Easing.Linear}
 Connections{target:panel.source;function onChanged(){panel.syncTransition()}}
 Connections{target:luma;function onReducedMotionChanged(){if(luma.reducedMotion){viewMotion.stop();panel.viewReveal=1;dayMotion.stop();panel.dayReveal=1}}}

 function goBack(){if(pickingFile){fileEvent="";return}if(calendarOpen){calendarOpen=false;return}if(!source||!source.back())closed()}
 function initialScroll(){updateRange(true)}
 Keys.onEscapePressed:event=>{goBack();event.accepted=true}
 component Action:Button {
  flat:true;hoverEnabled:true;font.pixelSize:12;implicitWidth:Math.max(34,contentItem.implicitWidth+18);implicitHeight:32
  background:Item{}
  contentItem:Text{text:parent.text;color:parent.enabled?(parent.down?"#8facbe":"#e2e9ee"):"#59616a";font:parent.font;horizontalAlignment:Text.AlignHCenter;verticalAlignment:Text.AlignVCenter}
  opacity:enabled?1:.6
 }
 ColumnLayout {
  anchors.fill:parent;anchors.margins:12;spacing:9
  opacity:.15+.85*Math.min(1,panel.viewReveal*2)
  transform:Translate{y:12*(1-IslandMotion.settle(panel.viewReveal))}
  RowLayout {
   Layout.fillWidth:true;Layout.leftMargin:0;spacing:5
   ColumnLayout {
    Layout.fillWidth:true;spacing:3
    Text{text:panel.page==="grid"?(source?source.title:"Agenda"):panel.page==="detail"?"Evento":panel.page==="confirm"?"Revisar alteração":panel.page==="discard"?"Descartar alterações?":"Editar evento";color:"#f2f4f7";font.pixelSize:17;font.weight:Font.DemiBold;elide:Text.ElideRight;Layout.fillWidth:true}
    Text{visible:panel.page==="grid";text:source?source.subtitle:"";color:"#8795a2";font.pixelSize:11}
   }
   AgendaIconButton{kind:"previous";label:"Período anterior";visible:panel.page==="grid";enabled:source&&!source.busy&&!panel.pickingFile;onClicked:source.navigate(-1)}
   Action{text:"Hoje";visible:panel.page==="grid";enabled:source&&!source.busy&&!panel.pickingFile;onClicked:source.today()}
   AgendaIconButton{kind:"next";label:"Próximo período";visible:panel.page==="grid";enabled:source&&!source.busy&&!panel.pickingFile;onClicked:source.navigate(1)}
   IslandActionButton{symbol:"back";label:"Voltar";onClicked:panel.goBack()}
  }
  RowLayout {
   visible:panel.page==="grid";Layout.fillWidth:true;spacing:6
   Action{text:"Dia";enabled:!panel.pickingFile;opacity:source&&source.mode==="day"?1:.48;onClicked:source.setMode('day')}
   Action{text:"Semana";enabled:!panel.pickingFile;opacity:source&&source.mode==="week"?1:.48;onClicked:source.setMode('week')}
   AgendaIconButton{objectName:"agendaDatePicker";enabled:!panel.pickingFile;visible:source&&source.mode==="day";rotation:panel.calendarReveal*12;scale:1+.06*panel.calendarReveal;kind:"calendar";label:"Escolher data";onClicked:panel.calendarOpen=!panel.calendarOpen}
   Item{Layout.fillWidth:true;visible:!panel.searchOpen}
   AgendaIconButton{kind:"search";label:"Buscar neste período";onClicked:{panel.searchOpen=!panel.searchOpen;if(panel.searchOpen)query.forceActiveFocus();else{query.text="";source.search("")}}}
   TextField {
    id:query;visible:panel.searchOpen;Layout.fillWidth:true;Layout.preferredHeight:30;placeholderText:"Buscar neste período";font.pixelSize:12;color:"#e4edf3";placeholderTextColor:"#76828e";selectByMouse:true
    background:Rectangle{color:"#101418";radius:8}
    onTextEdited:if(source)source.search(text)
   }
   AgendaIconButton{kind:"refresh";label:"Atualizar agenda";enabled:source&&!source.busy;onClicked:source.refresh()}
   AgendaIconButton{kind:"add";label:"Criar evento";enabled:source&&source.writable&&!source.busy;onClicked:source.newEvent()}
  }
  Text {
   Layout.fillWidth:true;visible:!!text;text:source?(source.busy?"Consultando agenda…":source.status):"Agenda indisponível"
   color:source&&source.stale?"#c0aa86":"#94a6b5";font.pixelSize:11;wrapMode:Text.Wrap
  }
  Item {
   id:gridPage;readonly property real calendarWidth:width-(Math.min(430,width*.52)+12)*Math.min(1,panel.pickerReveal);visible:panel.page==="grid";Layout.fillWidth:true;Layout.fillHeight:true
   ColumnLayout {
    transform:Translate{x:panel.dayDirection*64*(1-panel.dayReveal)}
    opacity:Math.min(1,.25+.75*panel.dayReveal)
    anchors.fill:parent;anchors.rightMargin:gridPage.width-gridPage.calendarWidth;spacing:4
    Row {
     Layout.fillWidth:true;Layout.leftMargin:43;height:32
     Repeater{model:source?source.days:[]
      Item {
       required property var modelData;width:(gridPage.calendarWidth-43)/(source.mode==="week"?7:1);height:32
       Text{anchors.centerIn:parent;text:modelData.weekday+"  "+modelData.day;color:modelData.today?"#c2e8ff":"#a5b1bd";font.pixelSize:12;font.weight:modelData.today?Font.DemiBold:Font.Normal}
       MouseArea{anchors.fill:parent;cursorShape:Qt.PointingHandCursor;onClicked:{source.chooseDate(modelData.date);source.setMode('day')}}
      }
     }
    }
    Row {
     id:allDayRow;Layout.fillWidth:true;Layout.leftMargin:43
     height:Math.min(92,Math.max(0,...(source?source.days:[]).map(d=>d.allDay.length))*25)
     Repeater{model:source?source.days:[]
      Flickable {
       required property var modelData;width:(gridPage.calendarWidth-43)/(source.mode==="week"?7:1);height:allDayRow.height;contentHeight:allDayColumn.height;clip:true
       Column{id:allDayColumn;width:parent.width;spacing:3
        Repeater{model:modelData.allDay
         Rectangle {
          required property var modelData;width:allDayColumn.width-4;height:22;radius:6;color:"#19232a"
          Text{anchors.fill:parent;anchors.margins:4;text:modelData.title;color:"#d9e4ec";font.pixelSize:10;elide:Text.ElideRight;textFormat:Text.PlainText}
          MouseArea{anchors.fill:parent;acceptedButtons:Qt.LeftButton|Qt.RightButton;onClicked:mouse=>{if(mouse.button===Qt.RightButton)panel.eventMenu(modelData.key,this,mouse.x,mouse.y);else source.activateEvent(modelData.key)}}
          ToolTip.visible:adHover.hovered;ToolTip.text:modelData.title+" · Dia inteiro";HoverHandler{id:adHover}
         }
        }
       }
      }
     }
    }
    Flickable {
     id:timeline;objectName:"agendaTimeline";Layout.fillWidth:true;Layout.fillHeight:true
     contentWidth:width;contentHeight:panel.hasTimed?Math.max(height,(panel.rangeEnd-panel.rangeStart)/60*panel.hourPixels):height;clip:true;boundsBehavior:Flickable.StopAtBounds
     ScrollBar.vertical:ScrollBar{policy:ScrollBar.AsNeeded}
     Component.onCompleted:Qt.callLater(panel.initialScroll)
     Item {
      id:hours;width:timeline.width;height:timeline.contentHeight
      Repeater{model:panel.hasTimed?Math.max(0,Math.ceil(panel.rangeEnd/60)-Math.ceil(panel.rangeStart/60)+1):0
       Item {
        required property int index;readonly property int hour:Math.ceil(panel.rangeStart/60)+index;y:(hour*60-panel.rangeStart)/60*panel.hourPixels;width:hours.width;height:panel.hourPixels
        Text{x:0;y:2;text:String(hour).padStart(2,'0')+":00";color:"#657581";font.pixelSize:10}
        Rectangle{x:43;width:parent.width-43;height:1;color:"#12191e"}
       }
      }
      Row {
       x:43;width:parent.width-43;height:parent.height
       Repeater{model:source?source.days:[]
        Item {
         id:dayColumn;required property var modelData;property int columns:source.mode==="week"?7:1
         width:(hours.width-43)/columns;height:hours.height
         Repeater{model:dayColumn.modelData.events
          Rectangle {
           id:block;required property var modelData;objectName:"agendaEvent-"+modelData.key+"-"+dayColumn.modelData.date;property real dx:0;property real dy:0;property bool resizing:false
           x:modelData.lane*dayColumn.width/modelData.lanes+2+dx
           y:(modelData.fromMinute-panel.rangeStart)/60*panel.hourPixels+(resizing?0:dy)
           width:Math.max(12,dayColumn.width/modelData.lanes-5)
           height:Math.max(22,(modelData.toMinute-modelData.fromMinute)/60*panel.hourPixels-2+(resizing?dy:0))
           radius:8;color:drag.pressed?"#263946":"#17232c";z:drag.pressed?10:1
           Column {
            anchors.fill:parent;anchors.margins:4;spacing:2;clip:true
            Text{width:parent.width;text:modelData.title;textFormat:Text.PlainText;color:"#e4edf4";font.pixelSize:source.mode==="week"?11:13;font.weight:Font.Medium;elide:Text.ElideRight}
            Text{width:parent.width;visible:block.height>38;text:modelData.timeLabel;color:"#9eafbc";font.pixelSize:10;elide:Text.ElideRight}
            Text{width:parent.width;visible:block.height>65&&!!modelData.location;text:modelData.location;textFormat:Text.PlainText;color:"#8195a4";font.pixelSize:10;elide:Text.ElideRight}
           }
           MouseArea {
            id:drag;anchors.fill:parent;acceptedButtons:Qt.LeftButton|Qt.RightButton;preventStealing:true;cursorShape:Qt.PointingHandCursor
            property point origin;property bool moved:false
            onPressed:mouse=>{if(mouse.button===Qt.RightButton){panel.eventMenu(modelData.key,drag,mouse.x,mouse.y);return}source.gesture(true);origin=mapToItem(hours,mouse.x,mouse.y);block.resizing=mouse.y>height-9;moved=false}
            onPositionChanged:mouse=>{
             if(!pressed||!(pressedButtons&Qt.LeftButton)||!source.writable||source.busy)return
             let p=mapToItem(hours,mouse.x,mouse.y);let y=p.y-origin.y;let x=p.x-origin.x
             if(Math.abs(y)>5||Math.abs(x)>8)moved=true
             if(moved){block.dy=Math.round(y/(panel.hourPixels/4))*(panel.hourPixels/4);block.dx=block.resizing?0:Math.round(x/dayColumn.width)*dayColumn.width}
            }
            onReleased:mouse=>{
             if(mouse.button===Qt.RightButton)return
             source.gesture(false)
             let minutes=Math.round(block.dy/(panel.hourPixels/4))*15+(block.resizing?0:Math.round(block.dx/dayColumn.width)*1440)
             block.dx=0;block.dy=0
             if(moved&&minutes)source.moveBlock(modelData.key,minutes,block.resizing?1:0)
             else if(!moved)source.activateEvent(modelData.key)
            }
            onCanceled:{source.gesture(false);block.dx=0;block.dy=0}
           }
           ToolTip.visible:eventHover.hovered&&!drag.pressed;ToolTip.text:modelData.title+"\n"+modelData.timeLabel;HoverHandler{id:eventHover}
          }
         }
         Rectangle{visible:dayColumn.modelData.today&&source&&source.nowMinute>=panel.rangeStart&&source.nowMinute<=panel.rangeEnd;y:source?(source.nowMinute-panel.rangeStart)/60*panel.hourPixels:0;height:1;width:parent.width;color:"#71b7de";z:20}
        }
       }
      }
     }
    }
   }
   WindowsShelfPanel {
    id:filePicker;objectName:"agendaFilePicker";x:gridPage.calendarWidth+12;y:0;width:Math.min(430,gridPage.width*.52);height:parent.height
    visible:panel.pickerReveal>.001;opacity:Math.min(1,panel.pickerReveal);enabled:panel.pickingFile
    transform:Translate{x:24*(1-panel.pickerReveal)}
    source:panel.source?panel.source.filesSource:null;uiFont:luma.fontFamily;reducedMotion:luma.reducedMotion;interactive:panel.pickingFile;choosingFile:true
    // Windows candidate uses a local reference shelf without transfers.
    onFileChosen:key=>{if(panel.source.linkFile(panel.fileEvent,key))panel.fileEvent=""}
    onBackRequested:panel.fileEvent=""
    onDismissRequested:panel.fileEvent=""
   }
   Text {
    anchors.horizontalCenter:parent.horizontalCenter;y:110
    visible:source&&!source.busy&&source.days.every(d=>!d.events.length&&!d.allDay.length)
    text:query.text?"Nenhum resultado neste período":source&&source.stale?"Nenhum evento carregado para este período":"Sem eventos neste período"
    color:"#7d8d99";font.pixelSize:12
   }
   Rectangle {
    objectName:"agendaCalendar";visible:panel.calendarReveal>.001;enabled:panel.calendarOpen;z:50;width:280;height:270;radius:18;color:"#090c10";x:0;y:12*(1-panel.calendarReveal)
    opacity:Math.min(1,panel.calendarReveal);scale:.88+.12*panel.calendarReveal;transformOrigin:Item.TopLeft
    ColumnLayout{anchors.fill:parent;anchors.margins:14;spacing:5
     RowLayout{Layout.fillWidth:true
      Action{text:"‹";onClicked:source.moveMonth(-1)}
      Text{text:source?source.monthTitle:"";color:"#eef2f5";font.pixelSize:13;Layout.fillWidth:true;horizontalAlignment:Text.AlignHCenter}
      Action{text:"›";onClicked:source.moveMonth(1)}
     }
     Grid{columns:7;spacing:0;Layout.fillWidth:true
      Repeater{model:["S","T","Q","Q","S","S","D"];Text{required property string modelData;width:36;height:22;text:modelData;color:"#6c7b87";horizontalAlignment:Text.AlignHCenter;font.pixelSize:10}}
      Repeater{model:source?source.monthDays:[]
       Item{required property var modelData;width:36;height:30
        Rectangle{anchors.centerIn:parent;width:28;height:28;radius:14;color:modelData.selected?"#253846":"transparent"}
        Text{anchors.centerIn:parent;text:modelData.day;color:modelData.today?"#a8dcfa":modelData.current?"#dce6ed":"#53616b";font.pixelSize:12}
        MouseArea{anchors.fill:parent;onClicked:{source.chooseDate(modelData.date);panel.calendarOpen=false;panel.initialScroll()}}
       }
      }
     }
    }
   }
  }
  ScrollView {
   visible:panel.page==="detail";Layout.fillWidth:true;Layout.fillHeight:true;clip:true;contentWidth:availableWidth
   ColumnLayout {
    width:parent.width;spacing:14
    Text{text:source?source.detail.title||"":"";font.pixelSize:23;font.weight:Font.DemiBold;color:"#f2f5f8";Layout.fillWidth:true;wrapMode:Text.Wrap;textFormat:Text.PlainText}
    Text{text:source?source.draft.startDate+"  "+(source.draft.allDay?"Dia inteiro":source.draft.startTime+" – "+source.draft.endTime)+(source.draft.endDate!==source.draft.startDate?" · até "+source.draft.endDate:""):"";color:"#b1c1cf";font.pixelSize:14}
    Text{text:source?source.detail.location||"":"";visible:!!text;color:"#aab9c5";wrapMode:Text.Wrap;Layout.fillWidth:true;textFormat:Text.PlainText}
    Text{text:source?source.detail.description||"":"";visible:!!text;color:"#b6c1ca";wrapMode:Text.Wrap;Layout.fillWidth:true;textFormat:Text.PlainText;font.pixelSize:13}
    RowLayout {
     Action{objectName:"agendaEdit";text:"Editar";enabled:source&&source.writable&&!source.busy;onClicked:source.editEvent(false)}
     Action{text:"Editar série";visible:source&&!!source.detail.recurring;enabled:source&&source.writable&&!source.busy;onClicked:source.editEvent(true)}
     Action{text:"Excluir";enabled:source&&source.writable&&!source.busy;onClicked:source.prepare(true)}
     Action{text:"Reunião ↗";visible:source&&!!source.detail.meetingUrl;onClicked:source.openSelected(true)}
     Action{text:"Google ↗";visible:source&&!!source.detail.url;onClicked:source.openSelected(false)}
    }
    Text{visible:source&&!source.writable&&!source.busy;text:"Agenda local em modo leitura. Edição e sincronização estão desativadas nesta prévia.";color:"#899aa8";font.pixelSize:11;wrapMode:Text.Wrap;Layout.fillWidth:true}
   }
  }
  ScrollView {
   visible:panel.page==="edit";Layout.fillWidth:true;Layout.fillHeight:true;contentWidth:availableWidth;clip:true
   ColumnLayout {
    width:parent.width;spacing:10
    Text{visible:source&&source.scope==="series";text:"Editando toda a série · datas do primeiro evento";color:"#c3b690";font.pixelSize:11}
    AgendaField{Layout.fillWidth:true;label:"Título";text:source?source.draft.title||"":"";onEdited:value=>source.setField('title',value)}
    RowLayout {
     Layout.fillWidth:true;spacing:12
     AgendaField{Layout.fillWidth:true;label:"Data inicial · AAAA-MM-DD";text:source?source.draft.startDate||"":"";onEdited:value=>source.setField('startDate',value)}
     AgendaField{Layout.preferredWidth:100;label:"Início";visible:source&&!source.draft.allDay;text:source?source.draft.startTime||"":"";onEdited:value=>source.setField('startTime',value)}
     AgendaField{Layout.fillWidth:true;label:"Data final · AAAA-MM-DD";text:source?source.draft.endDate||"":"";onEdited:value=>source.setField('endDate',value)}
     AgendaField{Layout.preferredWidth:100;label:"Término";visible:source&&!source.draft.allDay;text:source?source.draft.endTime||"":"";onEdited:value=>source.setField('endTime',value)}
    }
    RowLayout {
     CheckBox{ id:allDayToggle;text:"Dia inteiro";
      indicator:Rectangle{implicitWidth:18;implicitHeight:18;x:4;y:(parent.height-height)/2;radius:5;color:allDayToggle.checked?"#8fbad3":"#182128";Text{anchors.centerIn:parent;text:allDayToggle.checked?"✓":"";color:"#071016";font.pixelSize:13}}
      contentItem:Text{text:allDayToggle.text;leftPadding:28;verticalAlignment:Text.AlignVCenter;color:"#c7d4df";font.pixelSize:12}
checked:source?!!source.draft.allDay:false;onToggled:source.setField('allDay',checked)}
     Text{text:source?source.draft.zone||"":"";color:"#7f909e";font.pixelSize:11}
     Item{Layout.fillWidth:true}
    }
    RowLayout {
     Layout.fillWidth:true
     Text{text:"Repetição";color:"#94a3af";font.pixelSize:11}
     ComboBox {
      id:repeatBox;Layout.preferredWidth:185;textRole:"label";valueRole:"value"
      model:[{label:"Manter repetição atual",value:"KEEP"},{label:"Não repetir",value:"NONE"},{label:"Diariamente",value:"DAILY"},{label:"Semanalmente",value:"WEEKLY"},{label:"Mensalmente",value:"MONTHLY"}]
      currentIndex:Math.max(0,model.findIndex(r=>r.value===(source?source.draft.frequency:"NONE")))
      onActivated:source.setField('frequency',currentValue)
      background:Rectangle{color:"#11191f";radius:8}
      contentItem:Text{text:repeatBox.displayText;color:"#d4e0e8";font.pixelSize:12;verticalAlignment:Text.AlignVCenter;leftPadding:8;rightPadding:20;elide:Text.ElideRight}
      indicator:Text{x:parent.width-18;anchors.verticalCenter:parent.verticalCenter;text:"⌄";color:"#92a7b6"}
      popup:Popup{y:repeatBox.height;width:repeatBox.width;implicitHeight:contentItem.implicitHeight+12;padding:6;background:Rectangle{color:"#11191f";radius:10}
       contentItem:Column{Repeater{model:repeatBox.model;delegate:Action{required property var modelData;width:repeatBox.width-12;text:modelData.label;onClicked:{source.setField('frequency',modelData.value);repeatBox.popup.close()}}}}
      }
     }
     AgendaField{Layout.fillWidth:true;label:"Repetir até · opcional";placeholder:"AAAA-MM-DD";text:source?source.draft.until||"":"";onEdited:value=>source.setField('until',value)}
    }
    ColumnLayout {
     visible:source&&source.draft.frequency==="WEEKLY";Layout.fillWidth:true;spacing:6
     RowLayout {
      Layout.fillWidth:true
      Repeater{model:[{key:"MO",label:"Seg"},{key:"TU",label:"Ter"},{key:"WE",label:"Qua"},{key:"TH",label:"Qui"},{key:"FR",label:"Sex"},{key:"SA",label:"Sáb"},{key:"SU",label:"Dom"}]
       Action{
        required property var modelData;objectName:"agendaWeekday-"+modelData.key
        text:(source&&(source.draft.weekdays||[]).indexOf(modelData.key)>=0?"✓ ":"")+modelData.label
        opacity:source&&(source.draft.weekdays||[]).indexOf(modelData.key)>=0?1:.45
        Accessible.name:modelData.label+", "+(opacity===1?"selecionado":"não selecionado")
        onClicked:{let days=(source.draft.weekdays||[]).slice();let i=days.indexOf(modelData.key);if(i>=0)days.splice(i,1);else days.push(modelData.key);source.setField('weekdays',days)}
       }
      }
      Item{Layout.fillWidth:true}
     }
     AgendaField{Layout.preferredWidth:180;label:"A cada quantas semanas";text:source?String(source.draft.interval||1):"1";onEdited:value=>source.setField('interval',value)}
    }
    AgendaField{Layout.fillWidth:true;label:"Local";text:source?source.draft.location||"":"";onEdited:value=>source.setField('location',value)}
    Text{text:"Descrição";color:"#8b9aa9";font.pixelSize:11}
    TextArea{
     Layout.fillWidth:true;Layout.preferredHeight:105;text:source?source.draft.description||"":"";color:"#edf1f5";wrapMode:TextEdit.Wrap;selectByMouse:true;font.pixelSize:13
     background:Rectangle{color:"#101418";radius:9}
     onTextChanged:if(activeFocus&&source)source.setField('description',text)
    }

   }
  }
  RowLayout{visible:panel.page==="edit";Layout.fillWidth:true;
     Action{text:"Cancelar";onClicked:panel.goBack()}
     Action{objectName:"agendaReview";text:"Revisar e salvar";enabled:source&&source.canReview;onClicked:source.prepare(false)}
     Action{text:"Excluir série";visible:source&&source.scope==="series";enabled:source&&!source.busy;onClicked:source.prepare(true)}
    }
  ScrollView {
   visible:panel.page==="confirm";Layout.fillWidth:true;Layout.fillHeight:true;contentWidth:availableWidth;clip:true
   ColumnLayout {
    width:parent.width;spacing:16
    Text{text:source?source.review.title||"":"";color:"#edf2f6";font.pixelSize:21;wrapMode:Text.Wrap;Layout.fillWidth:true;textFormat:Text.PlainText}
    Text{text:source?(source.review.action==="calendar_delete"?"Excluir ":source.review.action==="calendar_create"?"Criar ":"Salvar alterações em ")+(source.review.scope==="series"?"toda a série":"este evento"):"";color:"#c4d2dc";font.pixelSize:14}
    Text{visible:source&&source.review.action!=="calendar_delete";text:source&&source.review.values?(source.review.values.startDate+"  "+(source.review.values.allDay?"Dia inteiro":source.review.values.startTime)+"  →  "+source.review.values.endDate+"  "+(source.review.values.allDay?"":source.review.values.endTime)+"\n"+(source.review.values.location||"")+"\n"+(source.review.values.description||"")+"\n"+({KEEP:"Repetição preservada",NONE:"Sem repetição",DAILY:"Diariamente",WEEKLY:"A cada "+(source.review.values?.interval||1)+" semana(s), "+(source.review.values?.weekdays||[]).map(d=>({MO:"segunda",TU:"terça",WE:"quarta",TH:"quinta",FR:"sexta",SA:"sábado",SU:"domingo"}[d])).join(", "),MONTHLY:"Mensalmente"}[source.review.values.frequency]||"")+(source.review.values.until?" até "+source.review.values.until:"")):"";color:"#a8b8c4";wrapMode:Text.Wrap;Layout.fillWidth:true;font.pixelSize:12;textFormat:Text.PlainText}
    Text{text:source&&source.review.participants?.length?"Os participantes receberão atualização:\n"+source.review.participants.join('\n'):"Sem envio de notificações a participantes.";color:"#b6a989";wrapMode:Text.Wrap;Layout.fillWidth:true;font.pixelSize:12;textFormat:Text.PlainText}

   }
  }
  RowLayout{visible:panel.page==="confirm";Layout.fillWidth:true;Action{text:"Voltar";enabled:source&&!source.busy;onClicked:source.back()}Action{objectName:"agendaCommit";text:source&&source.review.action==="calendar_delete"?"Confirmar exclusão":"Salvar";enabled:source&&!source.busy;onClicked:source.confirm()}}
  Item {
   visible:panel.page==="discard";Layout.fillWidth:true;Layout.fillHeight:true
   Column{anchors.centerIn:parent;spacing:20
    Text{text:"Suas alterações ainda não foram salvas.";color:"#c8d5df";font.pixelSize:14}
    Row{Action{text:"Continuar editando";onClicked:source.back()}Action{text:"Descartar";onClicked:source.discard()}}
   }
  }
 }
}
