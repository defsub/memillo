// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#include "Keys.h"

#include <libsecret/secret.h>
#include <memory>

namespace
{
const SecretSchema *schema()
{
    static const SecretSchema schema = [] {
        SecretSchema s{};
        s.name = "app.memillo.linux";
        s.attributes[0] = {"profile", SECRET_SCHEMA_ATTRIBUTE_STRING};
        return s;
    }();
    return &schema;
}

/** What went wrong, if anything did. */
QString taken(GError *error)
{
    const std::unique_ptr<GError, decltype(&g_error_free)> owned(error, g_error_free);
    return error ? QString::fromUtf8(error->message) : QString();
}
}

Keys::Keys(const QString &profile, QObject *parent)
    : QObject(parent)
    , m_profile(profile.isEmpty() ? QByteArrayLiteral("default") : profile.toUtf8())
    , m_quitting(g_cancellable_new())
{
    m_thread.setMaxThreadCount(1);
}

Keys::~Keys()
{
    // Reading can wait for a password nobody will type any more; writing is finished.
    g_cancellable_cancel(m_quitting);
    m_thread.waitForDone();
    g_object_unref(m_quitting);
}

void Keys::read(std::function<void(const QString &, const QString &)> answer)
{
    m_thread.start([this, answer = std::move(answer)] {
        GError *error = nullptr;
        gchar *found = secret_password_lookup_sync(schema(), m_quitting, &error, "profile", m_profile.constData(), nullptr);
        const QString token = QString::fromUtf8(found);
        secret_password_free(found);
        QMetaObject::invokeMethod(this, [answer, token, error = taken(error)] {
            answer(token, error);
        }, Qt::QueuedConnection);
    });
}

void Keys::write(const QString &token)
{
    m_thread.start([this, key = token.toUtf8()] {
        GError *error = nullptr;
        if (key.isEmpty()) {
            secret_password_clear_sync(schema(), nullptr, &error, "profile", m_profile.constData(), nullptr);
        } else {
            // The label is the name the wallet shows.
            const QByteArray label = m_profile == "default" ? QByteArrayLiteral("Memillo") : "Memillo (" + m_profile + ')';
            secret_password_store_sync(schema(), SECRET_COLLECTION_DEFAULT, label.constData(), key.constData(), nullptr, &error, "profile", m_profile.constData(), nullptr);
        }
        if (const QString text = taken(error); !text.isEmpty()) {
            QMetaObject::invokeMethod(this, [this, text] {
                Q_EMIT failed(text);
            }, Qt::QueuedConnection);
        }
    });
}
