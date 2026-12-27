#!/bin/sh
# Copyright 2026 defsub
# SPDX-License-Identifier: AGPL-3.0-or-later

# Builds build/memillo-server_<version>_<arch>.deb: the server, its systemd unit and the user memillo.
# For this machine's kind of processor, or ARCH, such as arm64. DEBFULLNAME and DEBEMAIL name the maintainer.
set -eu
umask 022
cd "$(dirname "$0")/.."

# With the time, so that apt sees each build as an update; and before 1.0.0, which has none.
version=${VERSION:-1.0.0~dev.$(date -u +%Y%m%d.%H%M%S)}
arch=${ARCH:-$(dpkg --print-architecture)}
maintainer=Memillo
test -z "${DEBEMAIL:-}" || maintainer="${DEBFULLNAME:-Memillo} <$DEBEMAIL>"
pkg=memillo-server

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
dest=$work/$pkg
doc=$dest/usr/share/doc/$pkg
mkdir -p "$dest/DEBIAN" "$dest/usr/bin" "$dest/usr/lib/systemd/system" "$dest/usr/lib/sysusers.d" "$doc"

(cd server && CGO_ENABLED=0 GOOS=linux GOARCH="$arch" go build -trimpath -ldflags '-s -w' -o "$dest/usr/bin/$pkg" ./cmd/memillo-server)
install -m 644 server/memillo.service "$dest/usr/lib/systemd/system/"
echo 'u memillo - "Memillo server" /var/lib/memillo' > "$dest/usr/lib/sysusers.d/$pkg.conf"
cat > "$doc/copyright" <<'EOF'
Format: https://www.debian.org/doc/packaging-manuals/copyright-format/1.0/
Upstream-Name: Memillo

Files: *
Copyright: 2026 defsub
License: AGPL-3.0-or-later
 See https://www.gnu.org/licenses/agpl-3.0.html
EOF

cat > "$dest/DEBIAN/control" <<EOF
Package: $pkg
Version: $version
Architecture: $arch
Maintainer: $maintainer
Installed-Size: $(du -sk "$dest/usr" | cut -f1)
Depends: systemd, init-system-helpers
Section: web
Priority: optional
Description: Shopping lists, notes and to-dos on your own server
 The server for the Memillo apps, with its web page. It listens on
 127.0.0.1:3070, for a web server with HTTPS in front of it, and keeps
 everything in /var/lib/memillo.
EOF

# As debhelper would write them. Removing the package, even purging it, leaves /var/lib/memillo: it has people's notes.
cat > "$dest/DEBIAN/postinst" <<'EOF'
#!/bin/sh
set -e
if [ "$1" = configure ]; then
    systemd-sysusers /usr/lib/sysusers.d/memillo-server.conf
    deb-systemd-helper unmask memillo.service >/dev/null || true
    if deb-systemd-helper --quiet was-enabled memillo.service; then
        deb-systemd-helper enable memillo.service >/dev/null || true
    else
        deb-systemd-helper update-state memillo.service >/dev/null || true
    fi
    if [ -d /run/systemd/system ]; then
        systemctl --system daemon-reload >/dev/null || true
        if [ -n "$2" ]; then action=restart; else action=start; fi
        deb-systemd-invoke $action memillo.service >/dev/null || true
    fi
fi
EOF
cat > "$dest/DEBIAN/prerm" <<'EOF'
#!/bin/sh
set -e
if [ "$1" = remove ] && [ -d /run/systemd/system ]; then
    deb-systemd-invoke stop memillo.service >/dev/null || true
fi
EOF
cat > "$dest/DEBIAN/postrm" <<'EOF'
#!/bin/sh
set -e
if [ "$1" = remove ] && [ -d /run/systemd/system ]; then
    systemctl --system daemon-reload >/dev/null || true
fi
if [ "$1" = purge ] && [ -x /usr/bin/deb-systemd-helper ]; then
    deb-systemd-helper purge memillo.service >/dev/null || true
fi
EOF
chmod 755 "$dest/DEBIAN/postinst" "$dest/DEBIAN/prerm" "$dest/DEBIAN/postrm"

mkdir -p build
dpkg-deb --root-owner-group -Zxz --build "$dest" "build/${pkg}_${version}_$arch.deb"
