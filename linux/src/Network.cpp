// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#include "Network.h"

#include "memillo.h"

#include <QJsonDocument>
#include <QJsonObject>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QTimer>

using namespace Qt::StringLiterals;

namespace
{
void answer(qint64 id, const QJsonObject &about, const QByteArray &body = {})
{
    memillo_fetched(id, QJsonDocument(about).toJson(QJsonDocument::Compact).constData(), body.constData(), body.size());
}

/** Whether there was no whole answer: Qt has errors for unwelcome ones as well. */
bool isBroken(const QNetworkReply *reply)
{
    const auto error = reply->error();
    // Below 200 are those of the connection and of proxies.
    return !reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).isValid()
        || (error != QNetworkReply::NoError && (error < 200 || error == QNetworkReply::ProtocolFailure));
}
}

Network::Network()
    : m_there(new QObject)
{
    m_thread.setObjectName(u"network"_s);
    m_there->moveToThread(&m_thread);
    connect(&m_thread, &QThread::finished, m_there, &QObject::deleteLater);
    m_thread.start();
}

Network::~Network()
{
    m_thread.quit();
    m_thread.wait();
}

void Network::fetch(qint64 id, const char *request)
{
    QMetaObject::invokeMethod(
        m_there,
        [this, id, request = QByteArray(request)] {
            if (!request.isNull()) {
                start(id, request);
            } else if (auto *reply = m_replies.take(id)) {
                reply->disconnect(m_there);
                reply->abort();
                reply->deleteLater();
            }
        },
        Qt::QueuedConnection);
}

void Network::start(qint64 id, const QByteArray &json)
{
    if (!m_manager) {
        m_manager = new QNetworkAccessManager(m_there);
    }
    const QJsonObject asked = QJsonDocument::fromJson(json).object();
    QNetworkRequest request(QUrl(asked["url"_L1].toString()));
    request.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::ManualRedirectPolicy);
    request.setAttribute(QNetworkRequest::CookieLoadControlAttribute, QNetworkRequest::Manual);
    request.setAttribute(QNetworkRequest::CookieSaveControlAttribute, QNetworkRequest::Manual);
    request.setTransferTimeout(asked["socketTimeout"_L1].toInt());
    const QJsonObject headers = asked["headers"_L1].toObject();
    for (auto header = headers.begin(); header != headers.end(); ++header) {
        request.setRawHeader(header.key().toLatin1(), header.value().toString().toUtf8());
    }

    const QByteArray method = asked["method"_L1].toString().toLatin1();
    // With a body, if an empty one, so that its length is said.
    QNetworkReply *reply = method == "GET" ? m_manager->get(request) : m_manager->sendCustomRequest(request, method, asked["body"_L1].toString().toUtf8());
    m_replies.insert(id, reply);
    connect(reply, &QNetworkReply::finished, m_there, [this, id, reply] {
        finished(id, reply);
    });
    // Qt's own is for the whole time without a byte.
    if (const int connecting = asked["connectTimeout"_L1].toInt()) {
        auto *timer = new QTimer(reply);
        timer->setSingleShot(true);
        connect(timer, &QTimer::timeout, reply, &QNetworkReply::abort);
        connect(reply, &QNetworkReply::requestSent, timer, &QTimer::stop);
        timer->start(connecting);
    }
}

void Network::finished(qint64 id, QNetworkReply *reply)
{
    m_replies.remove(id);
    reply->deleteLater();
    if (isBroken(reply)) {
        answer(id, {{u"error"_s, reply->errorString()}});
        return;
    }
    QJsonObject headers;
    for (const auto &[name, value] : reply->rawHeaderPairs()) {
        // Qt has decompressed it, so these are no longer true.
        if (name.compare("Content-Encoding", Qt::CaseInsensitive) != 0 && name.compare("Content-Length", Qt::CaseInsensitive) != 0) {
            headers.insert(QString::fromLatin1(name), QString::fromUtf8(value));
        }
    }
    answer(id, {{u"status"_s, reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt()}, {u"headers"_s, headers}}, reply->readAll());
}
