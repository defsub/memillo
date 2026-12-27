// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO

/** Only for the tests, and only over HTTP: the app's requests go through Qt; see docs/decisions/002-the-core.md. */
actual fun realEngine(): HttpClientEngine = CIO.create()
