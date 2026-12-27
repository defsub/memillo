# Copyright 2026 defsub
# SPDX-License-Identifier: AGPL-3.0-or-later

# cpack in the build directory makes memillo_<version>_amd64.deb. It installs only on the Ubuntu or Debian
# release it was built on: it needs that Qt.

set(CPACK_GENERATOR DEB)
set(CPACK_PACKAGE_NAME memillo)
# apt sorts 1.0.0~dev before 1.0.0.
string(REPLACE "-" "~" CPACK_PACKAGE_VERSION "${MEMILLO_VERSION}")
set(CPACK_PACKAGE_VENDOR Memillo)
set(CPACK_PACKAGE_HOMEPAGE_URL https://memillo.app/)
# From the environment, as Debian's own tools take it.
if(DEFINED ENV{DEBEMAIL})
    set(CPACK_PACKAGE_CONTACT "$ENV{DEBFULLNAME} <$ENV{DEBEMAIL}>")
else()
    set(CPACK_PACKAGE_CONTACT Memillo)
endif()
set(CPACK_PACKAGING_INSTALL_PREFIX /usr)
set(CPACK_STRIP_FILES ON)
# Whatever the umask of whoever builds it.
set(CPACK_INSTALL_DEFAULT_DIRECTORY_PERMISSIONS
    OWNER_READ OWNER_WRITE OWNER_EXECUTE GROUP_READ GROUP_EXECUTE WORLD_READ WORLD_EXECUTE)
set(CPACK_DEBIAN_FILE_NAME DEB-DEFAULT)
set(CPACK_DEBIAN_PACKAGE_SECTION utils)
set(CPACK_DEBIAN_PACKAGE_DESCRIPTION "Notes and lists on your own server
Memillo keeps shopping lists, notes and to-dos on a Memillo server, the same
on all devices, and shared with others there. It has Markdown, labels, search
and reminders, and works offline.")

# The libraries it links. CPack leaves them out with only a warning if this is missing.
find_program(DPKG_SHLIBDEPS dpkg-shlibdeps)
if(NOT DPKG_SHLIBDEPS)
    message(WARNING "No package can be made: dpkg-shlibdeps is missing (dpkg-dev)")
endif()
set(CPACK_DEBIAN_PACKAGE_SHLIBDEPS ON)
get_filename_component(folder ${library} DIRECTORY)
set(CPACK_DEBIAN_PACKAGE_SHLIBDEPS_PRIVATE_DIRS ${folder})
# What it needs while running, which nothing links: a wallet for the token, and QML modules.
string(JOIN ", " CPACK_DEBIAN_PACKAGE_DEPENDS
    ca-certificates
    "kwallet6 | gnome-keyring"
    hicolor-icon-theme
    qml6-module-org-kde-coreaddons
    qml6-module-org-kde-desktop
    qml6-module-org-kde-kirigami
    qml6-module-org-kde-kirigamiaddons-datetime
    qml6-module-org-kde-kirigamiaddons-formcard
    qml6-module-org-kde-notifications
    qml6-module-qtqml-models
    qml6-module-qtquick
    qml6-module-qtquick-controls
    qml6-module-qtquick-layouts
    qml6-module-qtquick-window
    qt6-svg-plugins)
# Icons on other desktops.
set(CPACK_DEBIAN_PACKAGE_RECOMMENDS breeze-icon-theme)

include(CPack)
