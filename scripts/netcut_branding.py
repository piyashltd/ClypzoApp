#!/usr/bin/env python3
"""Deprecated 2026-12-31: build-time bitmap branding generation was
removed after the v1.11.2/v1.11.3 startup-crash regression. The
launcher banner/icon are the static in-repo vector assets
(tv-app/src/main/res/drawable/tv_banner.xml, ic_launcher.xml).
This script intentionally writes nothing.
"""
import sys

if __name__ == "__main__":
    print("netcut_branding: deprecated, static vector assets are used")
    sys.exit(0)
