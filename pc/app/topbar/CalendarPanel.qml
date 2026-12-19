import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
ColumnLayout {
    id: calendar
    property string fontFamily: "sans-serif"
    property date shownDate: new Date()
    property date today: new Date()
    spacing: 10
    function moveMonth(offset) { shownDate = new Date(shownDate.getFullYear(), shownDate.getMonth() + offset, 1) }
    component CalendarButton: Button {
        id: b; implicitWidth: 30; implicitHeight: 28
        contentItem: Text { text: b.text; color: "#edf2fa"; font.family: calendar.fontFamily; font.pixelSize: 15; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
        background: Rectangle { radius: 14; color: b.down ? "#35ffffff" : b.hovered ? "#20ffffff" : "#10ffffff" }
    }
    RowLayout {
        Layout.fillWidth: true
        Label { text: calendar.shownDate.toLocaleString(Qt.locale("pt_BR"), "MMMM yyyy"); font.family: calendar.fontFamily; font.pixelSize: 15; font.weight: Font.DemiBold; color: "#f4f6fa"; Layout.fillWidth: true }
        CalendarButton { text: "‹"; Accessible.name: "Mês anterior"; onClicked: calendar.moveMonth(-1) }
        CalendarButton { text: "›"; Accessible.name: "Próximo mês"; onClicked: calendar.moveMonth(1) }
    }
    DayOfWeekRow {
        Layout.fillWidth: true; locale: Qt.locale("pt_BR")
        delegate: Text { required property var model; text: model.shortName; font.family: calendar.fontFamily; font.pixelSize: 11; color: "#aeb7c9"; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
    }
    MonthGrid {
        Layout.fillWidth: true; Layout.preferredHeight: 228
        month: calendar.shownDate.getMonth(); year: calendar.shownDate.getFullYear(); locale: Qt.locale("pt_BR")
        delegate: Item {
            required property var model
            Rectangle { anchors.centerIn: parent; width: 27; height: 27; radius: 13.5; color: model.today ? "#3879df" : "transparent" }
            Text { anchors.centerIn: parent; text: model.day; color: model.month === calendar.shownDate.getMonth() ? "#f4f6fa" : "#626b7c"; font.family: calendar.fontFamily; font.pixelSize: 13; font.bold: model.today }
        }
    }
    CalendarButton { text: "Hoje"; implicitWidth: 72; Layout.alignment: Qt.AlignHCenter; onClicked: calendar.shownDate = new Date() }
}
