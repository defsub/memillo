// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#pragma once

#include <QObject>
#include <QThreadPool>
#include <functional>

typedef struct _GCancellable GCancellable;

/**
 * The token, in the desktop's Secret Service: KWallet on Plasma. The service may ask for the wallet's
 * password first, so it's spoken to on a thread of its own, one request after the other.
 */
class Keys : public QObject
{
    Q_OBJECT
public:
    /** `profile` keeps a test's key apart from the real one; normally empty. */
    explicit Keys(const QString &profile, QObject *parent = nullptr);
    /** Waits until the last change is kept. */
    ~Keys() override;

    /** The key, empty if there's none; `error` if the wallet can't say, such as when it stays locked. */
    void read(std::function<void(const QString &token, const QString &error)> answer);

    /** Keeps it, or forgets it if it's empty. */
    void write(const QString &token);

Q_SIGNALS:
    void failed(const QString &error);

private:
    const QByteArray m_profile;
    GCancellable *const m_quitting;
    QThreadPool m_thread;
};
