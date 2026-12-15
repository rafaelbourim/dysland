import QtQuick
import QtQuick.Shapes
Item {
 id:root
 // Transparent body; native backdrop remains continuous during magnification.
 Rectangle {anchors.fill:parent;radius:0;antialiasing:true;border.width:0
  gradient:Gradient{
   GradientStop{position:0;color:Qt.rgba(.88,.94,1,.065)}
   GradientStop{position:.26;color:Qt.rgba(.78,.87,.98,.030)}
   GradientStop{position:.70;color:Qt.rgba(.52,.64,.80,.020)}
   GradientStop{position:1;color:Qt.rgba(.84,.91,1,.055)}
  }
 }
 Shape {anchors.fill:parent;preferredRendererType:Shape.GeometryRenderer;antialiasing:true
  ShapePath {strokeColor:"transparent";strokeWidth:0
   fillGradient:RadialGradient{centerX:root.width*.18;centerY:-root.height*.55;centerRadius:root.width*.58;focalX:centerX;focalY:centerY
    GradientStop{position:0;color:Qt.rgba(.95,.98,1,.050)}
    GradientStop{position:.65;color:Qt.rgba(.9,.96,1,.010)}
    GradientStop{position:1;color:"transparent"}}
   PathSvg{path:'M0,0 H'+root.width+' V'+root.height+' H0 Z'}
  }
 }
}
