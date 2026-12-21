with open('backend/pyproject.toml') as f:
    content = f.read()
if 'python-multipart' not in content:
    old = 'dev = ["pytest", "httpx", "aiosqlite", "pyyaml", "psycopg2-binary"]'
    new = 'dev = ["pytest", "httpx", "aiosqlite", "pyyaml", "psycopg2-binary", "python-multipart"]'
    if old in content:
        content = content.replace(old, new)
        with open('backend/pyproject.toml', 'w') as f2:
            f2.write(content)
        print('Added python-multipart to dev extras')
    else:
        print('Could not find target line')
