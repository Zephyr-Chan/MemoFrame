# 兼容根目录启动方式，业务逻辑统一由 server/community.py 维护。
"""Compatibility entry for running the community service from the repository root."""
from server.community import Service, main

if __name__ == "__main__":
    main()
