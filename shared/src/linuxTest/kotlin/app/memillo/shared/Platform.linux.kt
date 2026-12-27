// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import io.ktor.client.engine.HttpClientEngine

actual fun realEngine(): HttpClientEngine = error("The Linux app's requests go through Qt; see docs/decisions/002-the-core.md")
