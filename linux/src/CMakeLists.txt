# Copyright 2026 defsub
# SPDX-License-Identifier: AGPL-3.0-or-later

add_library(memillo_bridge STATIC Core.cpp Core.h Network.cpp Network.h)
target_include_directories(memillo_bridge PUBLIC .)
target_link_libraries(memillo_bridge PUBLIC Qt6::Core memillo_core PRIVATE Qt6::Network)

# The pages, for the app and their test. Keys.cpp isn't in it: the test has one of its own, so that it leaves the
# wallet alone.
file(GLOB pages RELATIVE ${CMAKE_CURRENT_SOURCE_DIR} CONFIGURE_DEPENDS qml/*.qml)
add_library(memillo_pages STATIC)
set_source_files_properties(qml/Tints.qml PROPERTIES QT_QML_SINGLETON_TYPE TRUE)
ecm_add_qml_module(memillo_pages URI app.memillo GENERATE_PLUGIN_SOURCE
    SOURCES AppModel.cpp AppModel.h RowsModel.cpp RowsModel.h
    QML_FILES ${pages})
target_compile_definitions(memillo_pages PRIVATE TRANSLATION_DOMAIN="memillo")
target_link_libraries(memillo_pages PUBLIC memillo_bridge Qt6::Gui Qt6::Network Qt6::Qml Qt6::Quick Qt6::QuickControls2
    KF6::ColorScheme KF6::ConfigCore KF6::ConfigGui KF6::I18n KF6::I18nQml KF6::Kirigami)

add_executable(memillo main.cpp Keys.cpp Keys.h)
target_compile_definitions(memillo PRIVATE MEMILLO_VERSION="${MEMILLO_VERSION}" TRANSLATION_DOMAIN="memillo")
target_link_libraries(memillo PRIVATE memillo_pages memillo_pagesplugin Qt6::Widgets KF6::CoreAddons KF6::DBusAddons PkgConfig::SECRET)
# Only there: KDE's settings would add the folder it was built in.
set_target_properties(memillo PROPERTIES INSTALL_RPATH "\$ORIGIN/../${KDE_INSTALL_LIBDIR}/memillo" INSTALL_RPATH_USE_LINK_PATH OFF)
install(TARGETS memillo ${KDE_INSTALL_TARGETS_DEFAULT_ARGS})
