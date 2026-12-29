# SPDX-License-Identifier: AGPL-3.0-or-later
"""Build v9.7 with the same guardrails and local signing key as v9.5. No install by default."""
from install95 import main

if __name__ == "__main__":
    main("2026.12.0-watch5-v9.7", "271")
