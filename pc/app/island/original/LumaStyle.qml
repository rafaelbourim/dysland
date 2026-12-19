import QtQuick

// Values copied from the approved WPF Theme, DesignTokens and DockLayout.
// See ../STYLE-ORIGIN.json. Platform materials are adapted, not re-designed.
QtObject {
    readonly property color ink: "#f3f4f6"
    readonly property color muted: "#b7bbc5"
    readonly property color materialTop: "#fc282a30"
    readonly property color materialBottom: "#fa22242a"
    readonly property color control: "#18ffffff"
    readonly property color hover: "#20ffffff"
    readonly property color pressed: "#35ffffff"
    readonly property color selection: "#464a52"
    readonly property int panelRadius: 24
    readonly property int outerMargin: 14
    readonly property int panelPadding: 22
    readonly property int dockPlateHeight: 50
    readonly property int dockIcon: 36
    readonly property int dockStep: 48
    readonly property int dockBottom: 6
    readonly property int dockRadius: 16
}
