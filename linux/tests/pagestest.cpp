// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#include "AppModel.h"
#include "Demo.h"

#include <KAboutData>
#include <KLocalizedQmlContext>
#include <KLocalizedString>
#include <QApplication>
#include <QDir>
#include <QJsonArray>
#include <QQmlApplicationEngine>
#include <QQuickItem>
#include <QQuickStyle>
#include <QQuickWindow>
#include <QRegularExpression>
#include <QSignalSpy>
#include <QStandardPaths>
#include <QTemporaryDir>
#include <QtQml/qqmlextensionplugin.h>

using namespace Qt::StringLiterals;

Q_IMPORT_QML_PLUGIN(app_memilloPlugin)

/** The app as it's used, from the keyboard, with tools/demo.sh for a server. */
class PagesTest : public QObject
{
    Q_OBJECT
    Demo m_demo;
    std::unique_ptr<QQmlApplicationEngine> m_engine;
    QQuickWindow *m_window = nullptr;
    AppModel *m_model = nullptr;

    void begin()
    {
        m_engine = std::make_unique<QQmlApplicationEngine>();
        KLocalization::setupLocalizedContext(m_engine.get());
        m_engine->loadFromModule("app.memillo", "Main");
        QVERIFY(!m_engine->rootObjects().isEmpty());
        m_window = qobject_cast<QQuickWindow *>(m_engine->rootObjects()[0]);
        m_model = m_engine->singletonInstance<AppModel *>("app.memillo", "AppModel");
        m_window->requestActivate();
        QVERIFY(QTest::qWaitForWindowExposed(m_window));
    }
    void type(const QString &text)
    {
        for (const QChar c : text) {
            QTest::sendKeyEvent(QTest::Click, m_window, Qt::Key_unknown, QString(c), Qt::NoModifier);
        }
    }
    void key(Qt::Key key, Qt::KeyboardModifiers modifiers = Qt::NoModifier)
    {
        QTest::keyClick(m_window, key, modifiers);
        QTest::qWait(30);
    }
    /** Something that's shown and says this; in the dialog, if there is one. */
    QQuickItem *saying(const QString &text) const
    {
        // The dialogs are in a child of their own, which is looked at first.
        QList<QQuickItem *> items = {m_window->contentItem()};
        for (QQuickItem *item : m_window->contentItem()->childItems()) {
            if (item->inherits("QQuickOverlay")) {
                items << item;
            }
        }
        while (!items.isEmpty()) {
            QQuickItem *item = items.takeLast();
            if (item->isVisible()) {
                if (item->property("text").toString() == text) {
                    return item;
                }
                items += item->childItems();
            }
        }
        return nullptr;
    }
    void click(const QString &text)
    {
        QTRY_VERIFY2(saying(text), qPrintable(text));
        QQuickItem *item = saying(text);
        QTest::mouseClick(m_window, Qt::LeftButton, {}, item->mapToScene({item->width() / 2, item->height() / 2}).toPoint());
    }
    /** For a person to look at. */
    void picture(const QString &name)
    {
        const QString folder = qEnvironmentVariable("MEMILLO_PICTURES");
        if (!folder.isEmpty()) {
            QTest::qWait(500);
            m_window->grabWindow().save(folder + u'/' + name + u".png"_s);
        }
    }
    QStringList lines(bool checked = false) const
    {
        QStringList texts;
        for (const auto &row : m_model->lines()->rows()) {
            if (row["kind"_L1] == "item"_L1 && row["checked"_L1].toBool() == checked) {
                texts << row["text"_L1].toString();
            }
        }
        return texts;
    }
    QString idOf(const QString &title) const
    {
        for (const auto &row : m_model->shelf()->rows()) {
            if (row["title"_L1] == title) {
                return row["key"_L1].toString();
            }
        }
        return {};
    }
    QString body() const { return m_model->note()["body"_L1].toString(); }

private Q_SLOTS:
    void initTestCase()
    {
        m_demo.start();
        begin();
    }
    void cleanupTestCase()
    {
        m_engine.reset();
    }
    void init()
    {
        // The app's own pages must not complain; except about what Kirigami does whenever it makes a page.
        QTest::failOnWarning(QRegularExpression(u"app/memillo/(?!.*not placed in the graphics scene)"_s));
    }

    void signIn()
    {
        QTRY_COMPARE(m_model->state(), AppModel::Ready);
        QTRY_VERIFY(m_window->activeFocusItem());
        QTest::qWait(300);
        picture(u"1-sign-in"_s);
        type(m_demo.url());
        key(Qt::Key_Return);
        type(u"ana"_s);
        key(Qt::Key_Return);
        type(u"password"_s);
        key(Qt::Key_Return);
        QTRY_VERIFY(!idOf(u"Groceries"_s).isEmpty());
        QTest::qWait(300);
        picture(u"2-shelf"_s);
    }

    void aListFromTheKeyboard()
    {
        key(Qt::Key_Return); // the first card: Groceries is pinned
        QTRY_COMPARE(m_model->note()["title"_L1].toString(), u"Groceries"_s);
        QTRY_COMPARE(lines(), (QStringList{u"Milk"_s, u"Bread"_s}));
        QTest::qWait(300);
        key(Qt::Key_Space);
        QTRY_COMPARE(lines(true), (QStringList{u"Milk"_s, u"Eggs"_s}));
        key(Qt::Key_Z, Qt::ControlModifier);
        QTRY_COMPARE(lines(), (QStringList{u"Milk"_s, u"Bread"_s}));
        picture(u"3-list"_s);
        key(Qt::Key_Home);
        key(Qt::Key_Down, Qt::ControlModifier | Qt::ShiftModifier);
        QTRY_COMPARE(lines(), (QStringList{u"Bread"_s, u"Milk"_s}));
        key(Qt::Key_BracketRight, Qt::ControlModifier);
        QTRY_VERIFY(m_model->lines()->at(1)["sub"_L1].toBool());
        key(Qt::Key_BracketLeft, Qt::ControlModifier);
        QTRY_VERIFY(!m_model->lines()->at(1)["sub"_L1].toBool());
    }

    void dragAnItem()
    {
        // The last move is still being shown.
        QTest::qWait(600);
        const auto *heading = m_window->findChild<QQuickItem *>(u"heading"_s);
        QPoint at = heading->mapToScene({heading->width() - 18, heading->height() + 18}).toPoint();
        QTest::mouseMove(m_window, at);
        QTest::qWait(50);
        QTest::mousePress(m_window, Qt::LeftButton, {}, at);
        for (int i = 0; i < 12; ++i) {
            QTest::mouseMove(m_window, at += QPoint(0, 3));
            QTest::qWait(20);
        }
        QTest::mouseRelease(m_window, Qt::LeftButton, {}, at);
        QTest::qWait(100);
        QTRY_COMPARE(lines(), (QStringList{u"Milk"_s, u"Bread"_s}));
        // It stays, also when the core has said what it made of it.
        QTest::qWait(500);
        QCOMPARE(lines(), (QStringList{u"Milk"_s, u"Bread"_s}));
        m_model->run(u"move"_s, {{u"item"_s, m_model->lines()->at(0)["key"_L1]}, {u"index"_s, 1}, {u"sub"_s, false}});
        QTRY_COMPARE(lines(), (QStringList{u"Bread"_s, u"Milk"_s}));
    }

    void addItems()
    {
        m_model->create(u"list"_s);
        QTRY_COMPARE(m_window->activeFocusItem() ? m_window->activeFocusItem()->property("field").toString() : QString(), u"title"_s);
        type(u"Party"_s);
        key(Qt::Key_Return);
        for (const auto &item : {u"Plates"_s, u"Candles"_s, u"Cake"_s}) {
            type(item);
            key(Qt::Key_Return);
        }
        QTRY_COMPARE(lines(), (QStringList{u"Plates"_s, u"Candles"_s, u"Cake"_s}));
        QTRY_COMPARE(m_model->note()["title"_L1].toString(), u"Party"_s);
        // Again: it says so, and adds nothing.
        type(u"cake"_s);
        key(Qt::Key_Return);
        QTest::qWait(100);
        QCOMPARE(lines().size(), 3);
        // What was there before is offered as it's typed.
        const QString candles = m_model->lines()->at(1)["key"_L1].toString();
        m_model->run(u"deleteItem"_s, {{u"item"_s, candles}});
        QTRY_COMPARE(lines().size(), 2);
        type(u"can"_s);
        key(Qt::Key_Down);
        picture(u"4-suggestion"_s);
        // The items are below the title and the box, also when that grows.
        const auto *heading = m_window->findChild<QQuickItem *>(u"heading"_s);
        QVERIFY(heading && heading->height() > 0);
        QTRY_COMPARE(heading->parentItem()->height(), heading->height());
        key(Qt::Key_Return);
        QTRY_VERIFY(lines().contains(u"Candles"_s));
        // Pasted lines are an item each.
        m_model->copy(u"- Balloons\n- [ ] Napkins"_s);
        key(Qt::Key_V, Qt::ControlModifier);
        QTRY_VERIFY(lines().contains(u"Napkins"_s) && lines().contains(u"Balloons"_s));
    }

    void writeAText()
    {
        key(Qt::Key_N, Qt::ControlModifier);
        QTRY_VERIFY(m_model->isNew(m_model->noteId()));
        QTRY_COMPARE(m_window->activeFocusItem() ? m_window->activeFocusItem()->property("field").toString() : QString(), u"title"_s);
        type(u"Trip"_s);
        key(Qt::Key_Return);
        QTRY_COMPARE(m_window->activeFocusItem() ? m_window->activeFocusItem()->property("field").toString() : QString(), u"text"_s);
        type(u"# Pack"_s);
        key(Qt::Key_Return);
        type(u"- [ ] tent"_s);
        key(Qt::Key_Return);
        type(u"map"_s);
        QTRY_COMPARE(body(), u"# Pack\n- [ ] tent\n- [ ] map"_s);
        // Another device writes above, while the cursor is at the end.
        m_model->run(u"setText"_s, {{u"id"_s, m_model->noteId()}, {u"text"_s, u"# Pack it\n- [ ] tent\n- [ ] map"_s}});
        QTest::qWait(200);
        type(u"s"_s);
        QTRY_COMPARE(body(), u"# Pack it\n- [ ] tent\n- [ ] maps"_s);
        picture(u"5-write"_s);
        key(Qt::Key_Escape);
        QTest::qWait(200);
        m_model->run(u"setText"_s, {{u"id"_s, m_model->noteId()}, {u"text"_s, QString(body() + u"\n\nSee **the** [site](https://example.org), `code`:\n\n> quoted\n\n```\nx = 1\n```\n\n| a | b |\n|---|--:|\n| 1 | 2 |\n\n1. one\n2. two"_s)}});
        QTest::qWait(200);
        picture(u"6-read"_s);
    }

    void panels_data()
    {
        QTest::addColumn<int>("key");
        QTest::newRow("color") << int(Qt::Key_C);
        QTest::newRow("labels") << int(Qt::Key_L);
        QTest::newRow("share") << int(Qt::Key_S);
        QTest::newRow("remind") << int(Qt::Key_R);
        QTest::newRow("versions") << int(Qt::Key_H);
    }
    void panels()
    {
        QFETCH(int, key);
        this->key(Qt::Key(key), Qt::ControlModifier | Qt::ShiftModifier);
        QTest::qWait(500);
        picture(u"7-"_s + QString::fromLatin1(QTest::currentDataTag()));
        if (key == Qt::Key_L) {
            type(u"House/Garden"_s);
            this->key(Qt::Key_Return);
            QTRY_COMPARE(m_model->labels().size(), 1);
            QTRY_COMPARE(m_model->note()["labels"_L1].toList().size(), 1);
        } else if (key == Qt::Key_S) {
            type(u"nobody"_s);
            this->key(Qt::Key_Return);
            QTest::qWait(300);
            picture(u"7-share-nobody"_s);
            this->key(Qt::Key_A, Qt::ControlModifier);
            type(u"ben"_s);
            this->key(Qt::Key_Return);
            QTRY_COMPARE(m_model->note()["members"_L1].toList().size(), 1);
        } else if (key == Qt::Key_R) {
            this->key(Qt::Key_Return);
            QTRY_VERIFY(m_model->note()["reminder"_L1].toLongLong() > QDateTime::currentMSecsSinceEpoch());
        }
        this->key(Qt::Key_Escape);
        QTest::qWait(300);
        QVERIFY(!m_model->noteId().isEmpty());
    }

    void editAnItem()
    {
        m_model->show(idOf(u"Groceries"_s));
        QTRY_COMPARE(m_model->note()["title"_L1].toString(), u"Groceries"_s);
        QTest::qWait(300);
        QMetaObject::invokeMethod(m_window->property("commands").value<QObject *>()->property("notePage").value<QObject *>(), "takeFocus");
        key(Qt::Key_Home);
        key(Qt::Key_Return);
        QTest::qWait(500);
        type(u" rolls"_s);
        picture(u"8-item"_s);
        key(Qt::Key_Return);
        QTRY_VERIFY(lines().contains(u"Bread rolls"_s));
        QTest::qWait(300);
        key(Qt::Key_G, Qt::ControlModifier | Qt::ShiftModifier);
        picture(u"9-shopping"_s);
        key(Qt::Key_Escape);
    }

    void onlyTheBoxChecks()
    {
        QStringList things;
        for (int i = 10; i < 50; ++i) {
            things << u"Thing %1"_s.arg(i);
        }
        m_model->run(u"addLines"_s, {{u"note"_s, m_model->noteId()}, {u"text"_s, things.join(u'\n')}});
        QTRY_VERIFY(lines().contains(u"Thing 49"_s));
        key(Qt::Key_G, Qt::ControlModifier | Qt::ShiftModifier);
        QVERIFY(m_window->property("shopping").toBool());
        QTest::qWait(300);
        QTRY_VERIFY(saying(u"Thing 10"_s));
        QQuickItem *list = saying(u"Thing 10"_s);
        while (list && !list->inherits("QQuickListView")) {
            list = list->parentItem();
        }
        QVERIFY(list);
        list->setProperty("contentY", saying(u"Thing 20"_s)->mapToItem(list->property("contentItem").value<QQuickItem *>(), QPointF(0, 5)).y());
        QTest::qWait(500);
        const auto top = [&](const QString &text) { return saying(text)->mapToItem(list, QPointF()).y(); };
        const double first = top(u"Thing 20"_s);
        const double second = top(u"Thing 21"_s);
        QVERIFY(first < 0 && second > 0);

        click(u"Thing 23"_s);
        QTest::qWait(300);
        QVERIFY(lines().contains(u"Thing 23"_s));
        // The others stay where they are, or close the gap; but a row that's partly hidden may come into view.
        const auto check = [&](const QString &text, double x) {
            QTest::mouseClick(m_window, Qt::LeftButton, {}, saying(text)->mapToScene({x, saying(text)->height() - 8}).toPoint());
        };
        check(u"Thing 20"_s, 5);
        QTRY_VERIFY(lines(true).contains(u"Thing 20"_s));
        QTest::qWait(500);
        QVERIFY(qAbs(top(u"Thing 21"_s) - first) < 10);
        check(u"Thing 22"_s, 5);
        QTRY_VERIFY(lines(true).contains(u"Thing 22"_s));
        QTest::qWait(500);
        QVERIFY(qAbs(top(u"Thing 21"_s) - first) < 10);
        QVERIFY(qAbs(top(u"Thing 23"_s) - second) < 10);

        key(Qt::Key_Escape);
        for (const auto &row : m_model->lines()->rows()) {
            if (things.contains(row["text"_L1].toString())) {
                m_model->run(u"deleteItem"_s, {{u"item"_s, row["key"_L1]}});
            }
        }
        QTRY_VERIFY(!lines().contains(u"Thing 49"_s));
    }

    void aReminderRings()
    {
        QSignalSpy rang(m_model, &AppModel::rang);
        QSignalSpy silenced(m_model, &AppModel::silenced);
        m_model->run(u"remind"_s, {{u"note"_s, idOf(u"Groceries"_s)}, {u"time"_s, QDateTime::currentMSecsSinceEpoch() + 1500}});
        QVERIFY(rang.isEmpty());
        QTRY_COMPARE_WITH_TIMEOUT(rang.count(), 1, 10'000);
        m_model->run(u"reminded"_s, {{u"id"_s, rang[0][0].toMap()["key"_L1]}});
        QTRY_COMPARE(silenced.count(), 1);
    }

    void placesAndSearch()
    {
        key(Qt::Key_Escape);
        QTRY_VERIFY(m_model->noteId().isEmpty());
        QTest::qWait(300);
        picture(u"10-grid"_s);
        key(Qt::Key_F, Qt::ControlModifier);
        type(u"candl"_s);
        QTRY_COMPARE(m_model->shelf()->count(), 1);
        key(Qt::Key_Escape);
        QTRY_VERIFY(m_model->query().isEmpty());
        m_model->show(idOf(u"Paint"_s));
        QTRY_VERIFY(!m_model->noteId().isEmpty());
        QTest::qWait(200);
        key(Qt::Key_Delete, Qt::ControlModifier | Qt::ShiftModifier);
        QTRY_VERIFY(idOf(u"Paint"_s).isEmpty());
        key(Qt::Key_4, Qt::ControlModifier);
        QTRY_VERIFY(!idOf(u"Paint"_s).isEmpty());
        key(Qt::Key_1, Qt::ControlModifier);
        QTRY_VERIFY(!idOf(u"Groceries"_s).isEmpty());
    }

    void anEmptyNoteGoes()
    {
        const int before = m_model->shelf()->count();
        key(Qt::Key_N, Qt::ControlModifier);
        QTRY_COMPARE(m_model->shelf()->count(), before + 1);
        QTest::qWait(200);
        key(Qt::Key_Escape);
        key(Qt::Key_Escape);
        key(Qt::Key_Escape);
        QTRY_COMPARE(m_model->shelf()->count(), before);
    }

    void darkAndNarrow()
    {
        key(Qt::Key_Comma, Qt::ControlModifier | Qt::ShiftModifier);
        QTest::qWait(500);
        picture(u"11-settings"_s);
        key(Qt::Key_Escape);
        m_model->run(u"set"_s, {{u"theme"_s, u"Dark"_s}});
        m_model->show(idOf(u"Groceries"_s));
        QTest::qWait(500);
        picture(u"12-dark"_s);
        m_window->resize(420, 760);
        QTest::qWait(500);
        picture(u"13-narrow"_s);
        key(Qt::Key_Escape);
        QTRY_VERIFY(m_model->noteId().isEmpty());
        QTest::qWait(300);
        picture(u"14-narrow-shelf"_s);
        m_window->resize(1280, 800);
    }

    void itStaysSignedIn()
    {
        m_engine.reset();
        begin();
        QTRY_VERIFY(!idOf(u"Party"_s).isEmpty());
        QCOMPARE(m_model->session()["session"_L1].toString(), u"Open"_s);
    }

    void signInByCode()
    {
        key(Qt::Key_Comma, Qt::ControlModifier | Qt::ShiftModifier);
        QTest::qWait(500);
        click(u"Sign Out…"_s);
        QTest::qWait(500);
        picture(u"15-sign-out"_s);
        click(u"Sign Out"_s);
        QTRY_VERIFY(m_model->session()["session"_L1].toString() != "Open"_L1);
        QTRY_COMPARE(m_model->shelf()->count(), 0);
        QTest::qWait(500);
        type(m_demo.url());
        QTest::qWait(100);
        click(u"Sign in with another device or the browser"_s);
        const QRegularExpression code(u"^[A-Z0-9]{4}-?[A-Z0-9]{2,4}$"_s);
        QString shown;
        QTest::qWait(500);
        picture(u"16-code"_s);
        QTRY_VERIFY([&] {
            QList<QQuickItem *> items = {m_window->contentItem()};
            while (!items.isEmpty()) {
                QQuickItem *item = items.takeLast();
                if (item->isVisible()) {
                    if (const QString text = item->property("text").toString(); code.match(text).hasMatch()) {
                        shown = text;
                    }
                    items += item->childItems();
                }
            }
            return !shown.isEmpty();
        }());
        m_demo.approve(shown);
        QTRY_VERIFY_WITH_TIMEOUT(!idOf(u"Party"_s).isEmpty(), 20'000);
    }
};

int main(int argc, char *argv[])
{
    // A home of its own.
    QTemporaryDir home;
    for (const char *name : {"XDG_CONFIG_HOME", "XDG_DATA_HOME", "XDG_STATE_HOME", "XDG_CACHE_HOME"}) {
        const QString folder = home.path() + u'/' + QString::fromLatin1(name);
        QDir().mkpath(folder);
        qputenv(name, folder.toUtf8());
    }
    qputenv("QT_QPA_PLATFORM", "offscreen");
    qputenv("QT_QUICK_BACKEND", "software");
    QApplication app(argc, argv);
    QApplication::setQuitOnLastWindowClosed(false);
    KLocalizedString::setApplicationDomain("memillo");
    KAboutData::setApplicationData(KAboutData(u"memillo"_s, u"Memillo"_s, u"test"_s));
    QQuickStyle::setStyle(u"org.kde.desktop"_s);
    PagesTest test;
    return QTest::qExec(&test, argc, argv);
}

#include "pagestest.moc"
