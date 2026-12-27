// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import org.kde.coreaddons as KCoreAddons
import org.kde.kirigamiaddons.formcard as FormCard

FormCard.AboutPage {
    readonly property var known: KCoreAddons.AboutData
    // KDE has no name for this license, and would call it "Custom".
    aboutData: ({
        displayName: known.displayName, productName: known.productName, componentName: known.componentName,
        shortDescription: known.shortDescription, version: known.version, homepage: known.homepage,
        bugAddress: known.bugAddress, otherText: known.otherText, copyrightStatement: known.copyrightStatement,
        authors: known.authors, credits: known.credits, translators: known.translators, components: known.components,
        desktopFileName: known.desktopFileName, programLogo: known.desktopFileName,
        licenses: [{
            name: i18n("GNU Affero General Public License, version 3 or later"),
            text: i18n("Memillo is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.\n\nIt comes without any warranty. The whole license is at https://www.gnu.org/licenses/agpl-3.0.html"),
            spdx: "AGPL-3.0-or-later"
        }]
    })
}
