import os
os.environ['HAMSAFAR_TEST_POSTGRES_URL'] = 'postgresql://postgres:postgres@127.0.0.1:55432/postgres'
os.environ['HAMSAFAR_TEST_REDIS_URL'] = 'redis://127.0.0.1:56379/0'
os.environ['HAMSAFAR_REQUIRE_POSTGRES'] = '1'
os.environ['HAMSAFAR_REQUIRE_REDIS'] = '1'
from backend import main  # noqa
if __name__ == '__main__':
    main()
