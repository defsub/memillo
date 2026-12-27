// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#include "RowsModel.h"

#include <QSet>
#include <utility>

using namespace Qt::StringLiterals;

namespace
{
QString keyOf(const QVariantMap &row)
{
    return row["key"_L1].toString();
}
}

QVariant RowsModel::data(const QModelIndex &index, int role) const
{
    return checkIndex(index, CheckIndexOption::IndexIsValid) && role == Qt::UserRole ? m_rows[index.row()] : QVariant();
}

int RowsModel::find(const QVariant &key) const
{
    const QString wanted = key.toString();
    for (int i = 0; i < m_rows.size(); ++i) {
        if (keyOf(m_rows[i]) == wanted) {
            return i;
        }
    }
    return -1;
}

void RowsModel::move(int from, int to)
{
    if (from == to || from < 0 || to < 0 || from >= count() || to >= count()) {
        return;
    }
    // Qt counts the place after with the row still in it.
    beginMoveRows({}, from, from, {}, to > from ? to + 1 : to);
    m_rows.move(from, to);
    endMoveRows();
}

void RowsModel::setHeld(bool held)
{
    if (held == m_held) {
        return;
    }
    m_held = held;
    Q_EMIT heldChanged();
    if (!held && m_waiting) {
        setRows(*std::exchange(m_waiting, std::nullopt));
    }
}

void RowsModel::setRows(const QList<QVariantMap> &rows)
{
    if (m_held) {
        m_waiting = rows;
        return;
    }
    const int before = count();
    QSet<QString> wanted;
    for (const auto &row : rows) {
        wanted.insert(keyOf(row));
    }
    for (int i = count() - 1; i >= 0; --i) {
        if (!wanted.contains(keyOf(m_rows[i]))) {
            beginRemoveRows({}, i, i);
            m_rows.removeAt(i);
            endRemoveRows();
        }
    }
    for (int i = 0; i < rows.size(); ++i) {
        const QString key = keyOf(rows[i]);
        if (i >= count() || keyOf(m_rows[i]) != key) {
            const int last = find(key);
            if (last < 0) {
                beginInsertRows({}, i, i);
                m_rows.insert(i, rows[i]);
                endInsertRows();
                continue;
            }
            // The next one may be what moved, down: then it's one move instead of many.
            if (last == i + 1 && i + 1 < rows.size()) {
                const QString gone = keyOf(m_rows[i]);
                int to = i + 1;
                while (to < rows.size() && keyOf(rows[to]) != gone) {
                    ++to;
                }
                move(i, std::min<int>(to, count() - 1));
            }
            if (keyOf(m_rows[i]) != key) {
                move(find(key), i);
            }
        }
        if (m_rows[i] != rows[i]) {
            m_rows[i] = rows[i];
            Q_EMIT dataChanged(index(i), index(i));
        }
    }
    if (count() != before) {
        Q_EMIT countChanged();
    }
}
