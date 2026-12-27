// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#include "Core.h"
#include "Demo.h"

#include <QJsonArray>
#include <QSignalSpy>
#include <QTemporaryDir>

using namespace Qt::StringLiterals;

namespace
{
/** What was last said, and how often. */
struct Said {
    QJsonValue value;
    QJsonObject error;
    int times = 0;
};
Core::Answer into(Said &said)
{
    return [&said](const QJsonValue &value, const QJsonObject &error) {
        said.value = value;
        said.error = error;
        ++said.times;
    };
}
}

/** The core from the outside, through its C functions, with tools/demo.sh for a server. */
class CoreTest : public QObject
{
    Q_OBJECT
    Demo m_demo;

    void signIn(Core &core, const QString &user)
    {
        Said said;
        core.ask(u"signIn"_s, {{u"server"_s, m_demo.url()}, {u"user"_s, user}, {u"password"_s, u"password"_s}, {u"device"_s, u"test"_s}}, this, into(said));
        QTRY_COMPARE(said.times, 1);
        QVERIFY2(said.error.isEmpty(), qPrintable(said.error["message"_L1].toString()));
        QCOMPARE(said.value["signedIn"_L1], u"done"_s);
        core.now(u"start"_s);
    }
    static QJsonObject titled(const QJsonValue &shelf, const QString &title)
    {
        for (const auto &card : shelf.toArray()) {
            if (card["title"_L1] == title) {
                return card.toObject();
            }
        }
        return {};
    }
    static QStringList texts(const QJsonValue &note, const QString &part)
    {
        QStringList texts;
        for (const auto &line : note[part].toArray()) {
            texts << line["text"_L1].toString();
        }
        return texts;
    }

private Q_SLOTS:
    void initTestCase()
    {
        m_demo.start();
    }

    void aWrongPasswordIsRefused()
    {
        QTemporaryDir folder;
        Core core;
        QVERIFY(core.open(folder.path(), {}));
        Said said;
        core.ask(u"signIn"_s, {{u"server"_s, m_demo.url()}, {u"user"_s, u"ana"_s}, {u"password"_s, u"no"_s}, {u"device"_s, u"test"_s}}, this, into(said));
        QTRY_COMPARE(said.times, 1);
        QVERIFY(!said.error["kind"_L1].toString().isEmpty());
    }

    void twoPeopleShareAListAndAText()
    {
        QTemporaryDir one, two;
        Core ana, ben;
        QSignalSpy token(&ana, &Core::tokenChanged);
        QVERIFY(ana.open(one.path(), {}) && ben.open(two.path(), {}));
        signIn(ana, u"ana"_s);
        signIn(ben, u"ben"_s);
        QTRY_COMPARE(token.count(), 1);
        QVERIFY(!token[0][0].toString().isEmpty());

        Said hers, his;
        ana.follow(u"shelf"_s, {{u"place"_s, u"home"_s}}, this, into(hers));
        ben.follow(u"shelf"_s, {{u"place"_s, u"home"_s}}, this, into(his));
        QTRY_VERIFY(!titled(hers.value, u"Groceries"_s).isEmpty() && !titled(his.value, u"Groceries"_s).isEmpty());
        const QString id = titled(hers.value, u"Groceries"_s)["key"_L1].toString();

        Said herList, hisList;
        ana.follow(u"note"_s, {{u"id"_s, id}}, this, into(herList));
        ben.follow(u"note"_s, {{u"id"_s, id}}, this, into(hisList));
        QTRY_VERIFY(herList.times && hisList.times);
        QCOMPARE(texts(herList.value, u"open"_s), (QStringList{u"Milk"_s, u"Bread"_s}));

        // What was checked comes back, what's there isn't added twice.
        QCOMPARE(ana.now(u"add"_s, {{u"note"_s, id}, {u"text"_s, u"eggs"_s}})["added"_L1], u"unchecked"_s);
        QCOMPARE(ana.now(u"add"_s, {{u"note"_s, id}, {u"text"_s, u"MILK"_s}})["added"_L1], u"there"_s);
        QCOMPARE(ana.now(u"addLines"_s, {{u"note"_s, id}, {u"text"_s, u"- Rice\n- [ ] Crème fraîche 🥛\n"_s}}).toInt(), 2);
        QTRY_VERIFY(texts(hisList.value, u"open"_s).contains(u"Crème fraîche 🥛"_s));
        const QString milk = hisList.value["open"_L1][0]["key"_L1].toString();
        const auto undo = ben.now(u"check"_s, {{u"item"_s, milk}, {u"on"_s, true}});
        QTRY_VERIFY(texts(herList.value, u"checked"_s).contains(u"Milk"_s));
        ben.now(u"undo"_s, {{u"undo"_s, undo}});
        QTRY_VERIFY(texts(herList.value, u"open"_s).contains(u"Milk"_s));

        // Both write in one text: hers has a cursor, which stays where it was.
        const QString text = ana.now(u"create"_s, {{u"kind"_s, u"text"_s}}).toString();
        ana.now(u"setText"_s, {{u"id"_s, text}, {u"text"_s, u"one\ntwo\nthree"_s}});
        ana.now(u"share"_s, {{u"id"_s, text}, {u"user"_s, u"ben"_s}});
        Said herText, hisText;
        ana.follow(u"note"_s, {{u"id"_s, text}}, this, into(herText));
        ben.follow(u"note"_s, {{u"id"_s, text}}, this, into(hisText));
        QTRY_COMPARE(hisText.value["body"_L1], u"one\ntwo\nthree"_s);
        const auto edit = ana.now(u"edit"_s, {{u"note"_s, text}, {u"field"_s, u"text"_s}});
        QCOMPARE(edit["text"_L1], u"one\ntwo\nthree"_s);
        const int editor = edit["editor"_L1].toInt();
        QVERIFY(ana.now(u"typed"_s, {{u"editor"_s, editor}, {u"text"_s, u"one\ntwo\nthree!"_s}}).toBool());
        ben.now(u"setText"_s, {{u"id"_s, text}, {u"text"_s, u"zero\none\ntwo\nthree"_s}});
        QTRY_COMPARE(herText.value["body"_L1], u"zero\none\ntwo\nthree!"_s);
        QTRY_COMPARE(hisText.value["body"_L1], u"zero\none\ntwo\nthree!"_s);
        const auto now = ana.now(u"incoming"_s, {{u"editor"_s, editor}, {u"text"_s, u"one\ntwo\nthree!"_s}, {u"start"_s, 14}, {u"end"_s, 14}});
        QCOMPARE(now["text"_L1], u"zero\none\ntwo\nthree!"_s);
        QCOMPARE(now["start"_L1].toInt(), 19);
    }

    void changesOutliveTheAppAndTheConnection()
    {
        QTemporaryDir folder;
        QString kept;
        QString id;
        {
            Core core;
            connect(&core, &Core::tokenChanged, this, [&kept](const QString &token) { kept = token; });
            QVERIFY(core.open(folder.path(), {}));
            signIn(core, u"ben"_s);
            QTRY_VERIFY(!kept.isEmpty());
            core.now(u"stop"_s);
            m_demo.pause(true);
            id = core.now(u"create"_s, {{u"kind"_s, u"text"_s}}).toString();
            QVERIFY(core.now(u"setText"_s, {{u"id"_s, id}, {u"text"_s, u"offline"_s}}).toBool());
        }
        Core again;
        QVERIFY(again.open(folder.path(), kept));
        Said status, note;
        again.follow(u"status"_s, {}, this, into(status));
        again.follow(u"note"_s, {{u"id"_s, id}}, this, into(note));
        QTRY_COMPARE(note.value["body"_L1], u"offline"_s);
        QTRY_VERIFY(status.value["unsent"_L1].toInt() > 0);
        m_demo.pause(false);
        again.now(u"start"_s);
        QTRY_COMPARE_WITH_TIMEOUT(status.value["unsent"_L1].toInt(), 0, 20'000);
    }

    void aTextFromSomeoneElseCantHaveTagsOfItsOwn()
    {
        QTemporaryDir folder;
        Core core;
        QVERIFY(core.open(folder.path(), {}));
        const auto blocks = core.now(u"blocks"_s, {{u"text"_s, u"<img src=\"file:///etc/passwd\"> **a & b** `<b>` [x](https://e.org/?a=1&b=\"2)\n\n- [x] done"_s}});
        const QString html = blocks[0]["html"_L1].toString();
        QVERIFY2(!html.contains("<img"_L1) && html.contains("<b>a &amp; b</b>"_L1) && html.contains("<code>&lt;b&gt;</code>"_L1), qPrintable(html));
        QVERIFY2(blocks[1]["items"_L1][0]["checked"_L1].toBool(), qPrintable(html));
    }

    void whatCantBeDoneIsOnlySaidSo()
    {
        QTemporaryDir folder;
        Core core;
        QVERIFY(core.open(folder.path(), {}));
        QTest::ignoreMessage(QtWarningMsg, QRegularExpression(u".*nonsense.*"_s));
        QVERIFY(core.now(u"nonsense"_s).isUndefined());
        QTest::ignoreMessage(QtWarningMsg, QRegularExpression(u".*pin.*"_s));
        QVERIFY(core.now(u"pin"_s).isUndefined());
        Said said;
        core.follow(u"nonsense"_s, {}, this, into(said));
        QTRY_COMPARE(said.error["kind"_L1], u"bug"_s);
    }

    /** With a server that never answers, and one that hangs up. */
    void closingNeverWaits()
    {
        QTcpServer silent;
        QVERIFY(silent.listen(QHostAddress::LocalHost));
        for (int i = 0; i < 20; ++i) {
            QTemporaryDir folder;
            Said said;
            QElapsedTimer closing;
            {
                Core core;
                QVERIFY(core.open(folder.path(), {}));
                core.follow(u"settings"_s, {}, this, into(said));
                core.ask(u"signIn"_s, {{u"server"_s, u"http://127.0.0.1:%1"_s.arg(silent.serverPort())}, {u"user"_s, u"a"_s}, {u"password"_s, u"b"_s}, {u"device"_s, u"c"_s}}, this, into(said));
                if (i % 2) {
                    QTRY_VERIFY(silent.hasPendingConnections());
                    delete silent.nextPendingConnection();
                }
                said.times = 0;
                closing.start();
            }
            QVERIFY2(closing.elapsed() < 3000, qPrintable(QString::number(closing.elapsed())));
            QCoreApplication::processEvents();
            QCOMPARE(said.times, 0);
        }
    }
};

QTEST_GUILESS_MAIN(CoreTest)
#include "coretest.moc"
