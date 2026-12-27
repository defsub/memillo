# Copyright 2026 defsub
# SPDX-License-Identifier: AGPL-3.0-or-later

cmake_minimum_required(VERSION 3.28)

file(STRINGS ../gradle.properties version REGEX "^memillo.versionName=")
string(REGEX REPLACE ".*=" "" MEMILLO_VERSION "${version}")
string(REGEX MATCH "^[0-9.]+" number "${MEMILLO_VERSION}")
project(memillo VERSION ${number} LANGUAGES CXX)

find_package(ECM 6.20 REQUIRED NO_MODULE)
list(APPEND CMAKE_MODULE_PATH ${ECM_MODULE_PATH})
include(KDEInstallDirs)
include(KDECMakeSettings)
include(KDECompilerSettings NO_POLICY_SCOPE)
include(ECMQmlModule)
set(CMAKE_CXX_STANDARD 20)
set(QT_MIN 6.10)
set(KF_MIN 6.20)

find_package(Qt6 ${QT_MIN} REQUIRED COMPONENTS Core DBus Gui Network Qml Quick QuickControls2 Test Widgets)
find_package(KF6 ${KF_MIN} REQUIRED COMPONENTS ColorScheme Config CoreAddons DBusAddons I18n Kirigami)
find_package(PkgConfig REQUIRED)
pkg_check_modules(SECRET REQUIRED IMPORTED_TARGET libsecret-1)
qt_policy(SET QTP0001 NEW)
qt_policy(SET QTP0004 NEW)

# The shared core, built by Gradle, which knows by itself when there's nothing to do.
set(MEMILLO_JAVA_HOME "$ENV{JAVA_HOME}" CACHE PATH "JDK 17 or later, for Gradle")
if(NOT MEMILLO_JAVA_HOME AND EXISTS /usr/lib/jvm/java-17-openjdk-amd64)
    set(MEMILLO_JAVA_HOME /usr/lib/jvm/java-17-openjdk-amd64)
endif()
if(CMAKE_BUILD_TYPE STREQUAL "Debug")
    set(kind Debug)
    set(folder debugShared)
else()
    set(kind Release)
    set(folder releaseShared)
endif()
get_filename_component(root .. ABSOLUTE)
set(library ${root}/shared/build/bin/linuxX64/${folder}/libmemillo.so)
add_custom_target(core_library
    COMMAND ${CMAKE_COMMAND} -E env JAVA_HOME=${MEMILLO_JAVA_HOME}
        ./gradlew -q :shared:link${kind}SharedLinuxX64
    WORKING_DIRECTORY ${root}
    BYPRODUCTS ${library}
    COMMENT "Building the core with Gradle"
    USES_TERMINAL VERBATIM)
add_library(memillo_core SHARED IMPORTED)
set_target_properties(memillo_core PROPERTIES
    IMPORTED_LOCATION ${library}
    INTERFACE_INCLUDE_DIRECTORIES ${CMAKE_CURRENT_SOURCE_DIR}/core)
add_dependencies(memillo_core core_library)

add_subdirectory(src)
enable_testing()
add_subdirectory(tests)

# The core is for this app alone, so it's kept out of the system's libraries.
install(FILES ${library} DESTINATION ${KDE_INSTALL_LIBDIR}/memillo)
# Installed as a file, it isn't stripped with the rest.
install(CODE "
    if(CMAKE_INSTALL_DO_STRIP)
        execute_process(COMMAND \"${CMAKE_STRIP}\" \"\$ENV{DESTDIR}\${CMAKE_INSTALL_PREFIX}/${KDE_INSTALL_LIBDIR}/memillo/libmemillo.so\" COMMAND_ERROR_IS_FATAL ANY)
    endif()")
install(FILES data/app.memillo.linux.desktop DESTINATION ${KDE_INSTALL_APPDIR})
install(FILES data/app.memillo.linux.metainfo.xml DESTINATION ${KDE_INSTALL_METAINFODIR})
install(FILES data/memillo.notifyrc DESTINATION ${KDE_INSTALL_KNOTIFYRCDIR})
install(DIRECTORY data/icons/ DESTINATION ${KDE_INSTALL_ICONDIR})
install(FILES data/copyright DESTINATION ${KDE_INSTALL_DATADIR}/doc/memillo)
include(Package.cmake)
