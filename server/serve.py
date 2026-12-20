from waitress import serve

from app.api import create_app
from app import config


def main() -> None:
    app = create_app()
    serve(app, host=config.HOST, port=config.PORT)


if __name__ == "__main__":
    main()
