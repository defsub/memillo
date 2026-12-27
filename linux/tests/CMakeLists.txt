# Copyright 2026 defsub
# SPDX-License-Identifier: AGPL-3.0-or-later

add_executable(coretest coretest.cpp Demo.h)
target_link_libraries(coretest PRIVATE memillo_bridge Qt6::Network Qt6::Test)
add_test(NAME core COMMAND coretest)

# The app's own pages, without a screen, and in a session of its own: no wallet, and nobody's notifications.
# MEMILLO_PICTURES=folder has it leave pictures of them there.
add_executable(pagestest pagestest.cpp Demo.h FileKeys.cpp ../src/Keys.h)
target_compile_definitions(pagestest PRIVATE TRANSLATION_DOMAIN="memillo")
target_link_libraries(pagestest PRIVATE memillo_pages memillo_pagesplugin Qt6::Widgets KF6::CoreAddons Qt6::Test)
add_test(NAME pages COMMAND dbus-run-session --config-file=${CMAKE_CURRENT_SOURCE_DIR}/bus.conf -- $<TARGET_FILE:pagestest>)

set_tests_properties(core pages PROPERTIES ENVIRONMENT "DEMO=${root}/tools/demo.sh")

# What's inside stays inside, and the network is the system's.
add_test(NAME exports COMMAND ${CMAKE_CURRENT_SOURCE_DIR}/exports.sh ${library})
