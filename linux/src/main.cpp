// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#include <KAboutData>
#include <KDBusService>
#include <KLocalizedQmlContext>
#include <KLocalizedString>
#include <QApplication>
#include <QCommandLineParser>
#include <QIcon>
#include <QNetworkProxyFactory>
#include <QQmlApplicationEngine>
#include <QQuickStyle>
#include <QtQml/qqmlextensionplugin.h>

Q_IMPORT_QML_PLUGIN(app_memilloPlugin)

using namespace Qt::StringLiterals;

int main(int argc, char *argv[])
{
    // Not a QGuiApplication: KDE's style for Qt Quick draws with widgets.
    QApplication app(argc, argv);
    // Main.qml sees to it: it may stay for the reminders.
    QApplication::setQuitOnLastWindowClosed(false);
    KLocalizedString::setApplicationDomain("memillo");

    KAboutData about(u"memillo"_s, i18n("Memillo"), QStringLiteral(MEMILLO_VERSION), i18n("Notes and lists, on your own server"), KAboutLicense::Custom, i18n("© 2026 defsub"));
    about.setOrganizationDomain("memillo.app");
    about.setDesktopFileName(u"app.memillo.linux"_s);
    // Or it would be KDE's.
    about.setBugAddress({});
    KAboutData::setApplicationData(about);
    QApplication::setWindowIcon(QIcon::fromTheme(u"app.memillo.linux"_s));

    QCommandLineParser parser;
    const QCommandLineOption background(u"background"_s, i18n("Start without a window, for the reminders."));
    parser.addOption(background);
    about.setupCommandLine(&parser);
    parser.process(app);
    about.processCommandLine(&parser);

    if (qEnvironmentVariableIsEmpty("QT_QUICK_CONTROLS_STYLE")) {
        QQuickStyle::setStyle(u"org.kde.desktop"_s);
    }

    // One at a time: two would write to the same database. Starting it again shows the first.
    KDBusService service(qEnvironmentVariableIsEmpty("MEMILLO_PROFILE") ? KDBusService::Unique : KDBusService::Multiple);

    QNetworkProxyFactory::setUseSystemConfiguration(true);
    QQmlApplicationEngine engine;
    KLocalization::setupLocalizedContext(&engine);
    QObject::connect(&engine, &QQmlApplicationEngine::objectCreationFailed, &app, [] { QCoreApplication::exit(1); }, Qt::QueuedConnection);
    QObject::connect(&service, &KDBusService::activateRequested, &engine, [&engine](const QStringList &arguments) {
        QObject *window = engine.rootObjects().value(0);
        if (window && !arguments.contains("--background"_L1)) {
            QMetaObject::invokeMethod(window, "comeBack");
        }
    });
    engine.setInitialProperties({{u"visible"_s, !parser.isSet(background)}});
    engine.loadFromModule("app.memillo", "Main");
    return app.exec();
}
