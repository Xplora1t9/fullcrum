# Discord AI Art Generator

A Discord bot that generates AI images from text prompts using OpenAI's image generation API (modern successor to DALL·E 3).

## Features

- `/imagine` slash command
- Supports different image sizes (square, landscape, portrait)
- Clean embeds with the generated image attached
- Uses environment variables for secrets (never commit tokens)

## Setup

### 1. Create a Discord Bot

1. Go to [Discord Developer Portal](https://discord.com/developers/applications)
2. Create a **New Application**
3. Go to **Bot** → **Reset Token** → copy the token
4. Under **OAuth2 → URL Generator**:
   - Scopes: `bot`, `applications.commands`
   - Bot Permissions: `Send Messages`, `Attach Files`, `Use Slash Commands`
5. Invite the bot to your server using the generated URL

### 2. Get an OpenAI API Key

1. Go to [OpenAI API Keys](https://platform.openai.com/api-keys)
2. Create a new key
3. Add billing (image generation is paid)

> **Note:** Official DALL·E 3 has been retired. This bot uses the current OpenAI image models (e.g. `gpt-image-1` or later).

### 3. Install & Run

```bash
cd discord-ai-art
python -m venv venv
source venv/bin/activate          # Windows: venv\Scripts\activate
pip install -r requirements.txt
cp .env.example .env
# Edit .env and add your tokens
python bot.py
```

### 4. Usage

In any channel the bot can see:

```
/imagine prompt:a cyberpunk city at night raining neon
```

Optional size choices are available in the command.

## Environment Variables

| Variable | Description |
|----------|-------------|
| `DISCORD_TOKEN` | Your Discord bot token |
| `OPENAI_API_KEY` | Your OpenAI API key |
| `IMAGE_MODEL` | (Optional) Override the image model (default: `gpt-image-1`) |

## Security

- Never commit your `.env` file
- Never share your bot token or API key
- If a token was ever exposed, reset it immediately in the Discord Developer Portal and OpenAI dashboard

## License

MIT
