// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#pragma once

#include <QHash>
#include <QObject>
#include <QThread>

class QNetworkAccessManager;
class QNetworkReply;

/**
 * Makes the core's web requests with Qt, and so with the system's TLS. On a thread of its own: closing the
 * core waits on the app's.
 */
class Network : public QObject
{
    Q_OBJECT
public:
    Network();
    ~Network() override;

    /** As memillo_fetch, from any thread. */
    void fetch(qint64 id, const char *request);

private:
    void start(qint64 id, const QByteArray &request);
    void finished(qint64 id, QNetworkReply *reply);

    QThread m_thread;
    /** This and the replies belong to the thread. */
    QObject *m_there;
    QNetworkAccessManager *m_manager = nullptr;
    QHash<qint64, QNetworkReply *> m_replies;
};
