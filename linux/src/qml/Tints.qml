// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

pragma Singleton

import QtQuick
import org.kde.kirigami as Kirigami

/** The notes' colors, as on the web page. */
QtObject {
    readonly property var colors: ({
        red: ["#fbe3df", "#45272a", "#eec4bd", "#64393c"],
        orange: ["#fce8d5", "#46301f", "#eecdac", "#664730"],
        yellow: ["#fbf3cb", "#403a1d", "#e6da99", "#5e562d"],
        green: ["#e0f1da", "#263a27", "#bcdab2", "#3a5639"],
        teal: ["#d5efeb", "#1a3c3a", "#a9d6cf", "#2a5854"],
        blue: ["#dcebfa", "#213549", "#b4cfea", "#345069"],
        purple: ["#ebe3f8", "#362d4b", "#d0c0ea", "#50436d"],
        pink: ["#fae1ec", "#452939", "#ecbfd3", "#653d54"],
        brown: ["#efe6dc", "#3a3027", "#d8c7b5", "#56483b"],
        gray: ["#e6e9ea", "#30383a", "#cbd1d3", "#485355"]
    })
    readonly property var names: ({
        "": i18n("None"), red: i18n("Red"), orange: i18n("Orange"), yellow: i18n("Yellow"), green: i18n("Green"), teal: i18n("Teal"),
        blue: i18n("Blue"), purple: i18n("Purple"), pink: i18n("Pink"), brown: i18n("Brown"), gray: i18n("Gray")
    })
    function isDark(background) { return Kirigami.ColorUtils.brightnessForColor(background) === Kirigami.ColorUtils.Dark }
    /** `background` is the page's own, for a note without a color or with one this version doesn't know. */
    function paper(name, background) { return colors[name]?.[isDark(background) ? 1 : 0] ?? background }
    function edge(name, background, none) { return colors[name]?.[isDark(background) ? 3 : 2] ?? none }
}
