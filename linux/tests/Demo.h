// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#pragma once

#include <QElapsedTimer>
#include <QProcess>
#include <QRegularExpression>
#include <QTcpServer>
#include <QTest>
#include <csignal>

/** tools/demo.sh, a throwaway server with some notes, on a port of its own. */
class Demo
{
public:
    void start()
    {
        QTcpServer free;
        QVERIFY(free.listen(QHostAddress::LocalHost));
        m_url = QStringLiteral("http://127.0.0.1:%1").arg(free.serverPort());
        auto environment = QProcessEnvironment::systemEnvironment();
        environment.insert(QStringLiteral("PORT"), QString::number(free.serverPort()));
        free.close();
        m_process.setProcessEnvironment(environment);
        m_process.setProcessChannelMode(QProcess::MergedChannels);
        m_process.start(qEnvironmentVariable("DEMO"), {});
        QTRY_VERIFY2_WITH_TIMEOUT((m_said += m_process.readAll()).contains("Running at"), m_said.constData(), 60'000);
    }
    ~Demo()
    {
        // Not kill(): it has the server to stop and its folder to delete.
        m_process.terminate();
        m_process.waitForFinished(10'000);
    }
    QString url() const { return m_url; }
    /** Says yes to a code, as ana would on a device that's signed in. */
    void approve(const QString &code)
    {
        const auto token = QRegularExpression(QStringLiteral("token: (\\S+)")).match(QString::fromUtf8(m_said)).captured(1);
        QVERIFY(!token.isEmpty());
        QCOMPARE(QProcess::execute(QStringLiteral("curl"), {QStringLiteral("-sf"), QStringLiteral("-X"), QStringLiteral("POST"), QStringLiteral("-H"), QStringLiteral("Authorization: Bearer ") + token, m_url + QStringLiteral("/api/link/") + code}), 0);
    }
    /** Stops answering, as when the connection is lost; and goes on. */
    void pause(bool on) { QProcess::execute(QStringLiteral("pkill"), {on ? QStringLiteral("-STOP") : QStringLiteral("-CONT"), QStringLiteral("-P"), QString::number(m_process.processId())}); }

private:
    QProcess m_process;
    QByteArray m_said;
    QString m_url;
};
