// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// The test's Keys: a file in its own folder, instead of the wallet.

#include "Keys.h"

#include <QFile>
#include <QStandardPaths>
#include <QTimer>

namespace
{
QString path()
{
    return QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation) + QStringLiteral("/test-token");
}
}

Keys::Keys(const QString &, QObject *parent)
    : QObject(parent)
    , m_quitting(nullptr)
{
}

Keys::~Keys() = default;

void Keys::read(std::function<void(const QString &, const QString &)> answer)
{
    QTimer::singleShot(0, this, [answer] {
        QFile file(path());
        answer(file.open(QIODevice::ReadOnly) ? QString::fromUtf8(file.readAll()) : QString(), {});
    });
}

void Keys::write(const QString &token)
{
    QFile file(path());
    if (file.open(QIODevice::WriteOnly)) {
        file.write(token.toUtf8());
    }
}
