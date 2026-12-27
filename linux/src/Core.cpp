// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#include "Core.h"

#include "Network.h"
#include "memillo.h"

#include <QDir>
#include <QJsonArray>
#include <QJsonDocument>

using namespace Qt::StringLiterals;

namespace
{
QByteArray written(const QJsonObject &arguments)
{
    return QJsonDocument(arguments).toJson(QJsonDocument::Compact);
}

// Qt before 6.9 only reads whole documents, not a text or null by itself.
QJsonValue parsed(const QByteArray &json)
{
    return QJsonDocument::fromJson('[' + json + ']').array().at(0);
}
}

Core::Core(QObject *parent)
    : QObject(parent)
    , m_network(std::make_unique<Network>())
{
}

Core::~Core()
{
    // Waits until nothing more can be said. What was said before goes with this object's events.
    if (m_core) {
        memillo_close(m_core);
    }
    // The network after it, as saving may still need it.
}

bool Core::open(const QString &folder, const QString &token)
{
    Q_ASSERT(!m_core);
    if (!QDir().mkpath(folder)) {
        return false;
    }
    const QByteArray key = token.toUtf8();
    m_core = memillo_open(QFile::encodeName(folder).constData(), key.isEmpty() ? nullptr : key.constData(), &Core::say, &Core::fetch, this);
    return m_core;
}

qint64 Core::wait(QObject *receiver, Answer answer, bool once)
{
    Q_ASSERT(m_core);
    m_waiting.insert(++m_last, {receiver, std::move(answer), once});
    return m_last;
}

QJsonValue Core::now(const QString &name, const QJsonObject &arguments)
{
    Q_ASSERT(m_core);
    char *said = memillo_do(m_core, name.toUtf8().constData(), written(arguments).constData());
    const QJsonObject answer = QJsonDocument::fromJson(said).object();
    memillo_free(said);
    if (answer.contains("error"_L1)) {
        qWarning() << "The core can't" << name << answer["error"_L1].toObject()["kind"_L1].toString();
    }
    return answer["value"_L1];
}

qint64 Core::ask(const QString &name, const QJsonObject &arguments, QObject *receiver, Answer answer)
{
    const qint64 id = wait(receiver, std::move(answer), true);
    memillo_ask(m_core, id, name.toUtf8().constData(), written(arguments).constData());
    return id;
}

qint64 Core::follow(const QString &name, const QJsonObject &arguments, QObject *receiver, Answer answer)
{
    const qint64 id = wait(receiver, std::move(answer), false);
    memillo_follow(m_core, id, name.toUtf8().constData(), written(arguments).constData());
    return id;
}

void Core::cancel(qint64 id)
{
    if (m_waiting.remove(id)) {
        memillo_cancel(m_core, id);
    }
}

void Core::fetch(void *context, int64_t id, const char *request)
{
    static_cast<Core *>(context)->m_network->fetch(id, request);
}

void Core::say(void *context, int64_t id, const char *value, const char *error)
{
    auto *core = static_cast<Core *>(context);
    QMetaObject::invokeMethod(
        core,
        [core, id, value = QByteArray(value), error = QByteArray(error)] {
            core->said(id, value, error);
        },
        Qt::QueuedConnection);
}

void Core::said(qint64 id, const QByteArray &value, const QByteArray &error)
{
    if (id == MEMILLO_TOKEN_CHANGED) {
        Q_EMIT tokenChanged(parsed(value).toString());
        return;
    }
    const auto found = m_waiting.constFind(id);
    if (found == m_waiting.cend()) {
        return; // Canceled while this was on its way.
    }
    // A copy: the answer may ask, cancel, or delete its receiver.
    const Waiting waiting = *found;
    if (waiting.once) {
        m_waiting.erase(found);
    }
    if (!waiting.receiver) {
        cancel(id);
        return;
    }
    waiting.answer(parsed(value), parsed(error).toObject());
}
