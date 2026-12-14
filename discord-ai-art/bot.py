import os
import io
import discord
from discord import app_commands
from discord.ext import commands
from openai import AsyncOpenAI
from dotenv import load_dotenv

load_dotenv()

DISCORD_TOKEN = os.getenv("DISCORD_TOKEN")
OPENAI_API_KEY = os.getenv("OPENAI_API_KEY")
IMAGE_MODEL = os.getenv("IMAGE_MODEL", "gpt-image-1")

if not DISCORD_TOKEN or not OPENAI_API_KEY:
    raise ValueError("Missing DISCORD_TOKEN or OPENAI_API_KEY in .env")

intents = discord.Intents.default()
bot = commands.Bot(command_prefix="!", intents=intents)
openai_client = AsyncOpenAI(api_key=OPENAI_API_KEY)


@bot.event
async def on_ready():
    print(f"Logged in as {bot.user} (ID: {bot.user.id})")
    try:
        synced = await bot.tree.sync()
        print(f"Synced {len(synced)} command(s)")
    except Exception as e:
        print(f"Failed to sync commands: {e}")


@bot.tree.command(name="imagine", description="Generate an AI image from a text prompt")
@app_commands.describe(
    prompt="Describe the image you want to generate",
    size="Image size (square is default)",
)
@app_commands.choices(
    size=[
        app_commands.Choice(name="Square (1024x1024)", value="1024x1024"),
        app_commands.Choice(name="Landscape (1792x1024)", value="1792x1024"),
        app_commands.Choice(name="Portrait (1024x1792)", value="1024x1792"),
    ]
)
async def imagine(
    interaction: discord.Interaction,
    prompt: str,
    size: app_commands.Choice[str] = None,
):
    await interaction.response.defer(thinking=True)

    size_value = size.value if size else "1024x1024"

    try:
        result = await openai_client.images.generate(
            model=IMAGE_MODEL,
            prompt=prompt,
            size=size_value,
            n=1,
        )

        image_url = result.data[0].url

        # Download the image so we can attach it reliably
        async with bot.http._HTTPClient__session.get(image_url) as resp:
            if resp.status != 200:
                await interaction.followup.send("Failed to download the generated image.")
                return
            data = await resp.read()

        file = discord.File(io.BytesIO(data), filename="generated.png")

        embed = discord.Embed(
            title="AI Art Generated",
            description=f"**Prompt:** {prompt}",
            color=discord.Color.blurple(),
        )
        embed.set_image(url="attachment://generated.png")
        embed.set_footer(text=f"Requested by {interaction.user.display_name}")

        await interaction.followup.send(embed=embed, file=file)

    except Exception as e:
        await interaction.followup.send(f"❌ Error generating image:\n```{str(e)}```")


@bot.tree.command(name="ping", description="Check if the bot is alive")
async def ping(interaction: discord.Interaction):
    await interaction.response.send_message(
        f"Pong! Latency: {round(bot.latency * 1000)}ms"
    )


if __name__ == "__main__":
    bot.run(DISCORD_TOKEN)
