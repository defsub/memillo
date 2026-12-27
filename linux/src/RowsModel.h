// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#pragma once

#include <QAbstractListModel>
#include <QVariantMap>
#include <optional>
#include <qqmlregistration.h>

/**
 * Rows for a list, each a map with a "key" of its own. New rows take the place of the old ones with as little
 * change as possible, so that a list stays where it's scrolled, and each row's delegate stays with it.
 */
class RowsModel : public QAbstractListModel
{
    Q_OBJECT
    QML_ELEMENT
    QML_UNCREATABLE("")
    /** While a row is dragged: new rows wait until it's false again. */
    Q_PROPERTY(bool held MEMBER m_held WRITE setHeld NOTIFY heldChanged)
    Q_PROPERTY(int count READ count NOTIFY countChanged)
public:
    using QAbstractListModel::QAbstractListModel;

    int count() const { return m_rows.size(); }
    const QList<QVariantMap> &rows() const { return m_rows; }
    void setRows(const QList<QVariantMap> &rows);
    void setHeld(bool held);

    Q_INVOKABLE QVariantMap at(int index) const { return m_rows.value(index); }
    Q_INVOKABLE int find(const QVariant &key) const;
    /** Only here, for dragging: whoever has the rows is told after. */
    Q_INVOKABLE void move(int from, int to);

    int rowCount(const QModelIndex &parent = {}) const override { return parent.isValid() ? 0 : count(); }
    QVariant data(const QModelIndex &index, int role) const override;
    QHash<int, QByteArray> roleNames() const override { return {{Qt::UserRole, "row"}}; }

Q_SIGNALS:
    void countChanged();
    void heldChanged();

private:
    QList<QVariantMap> m_rows;
    bool m_held = false;
    std::optional<QList<QVariantMap>> m_waiting;
};
