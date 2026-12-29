# Clover's sharing server

Lets players with Clover see each other's custom items and name colours, and send each other messages. It is one Cloudflare Worker with
a small D1 database and a Durable Object for each player who chats and for each group, and fits in Cloudflare's free plan.

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/xittan-six/clover/tree/main/server)

## Setting it up
1. Press the button, sign in to Cloudflare and accept what it suggests. It makes the database by itself.
2. Copy the address it gives you, such as `https://clover-looks.example.workers.dev`. Opening it should say
   that the server is running.
3. Put the address after `share_server=` in `gradle.properties` and release Clover.

Clover versions already installed keep using the address they were built with, so don't rename the Worker.

## What it keeps
For each player: their account id, their looks, and when those last changed. Not their name, and no
address. A player's looks are removed when they turn sharing off.

For messages: who a player's friends are, who asked, who they blocked, and what is waiting for them. A message
or picture is deleted as soon as their game has it, or after a week. It is not end-to-end encrypted: whoever
runs the server could read what is waiting there. Only friends, where both said yes, can send each other
anything. A group keeps its name and who is in it, and is deleted when the last one leaves. Only a friend can ask someone into
a group, and nobody is in one before they said yes.

Uploads are signed with the key Mojang gives each player's game, and the server checks Mojang's signature
on it, so nobody can change someone else's looks. Anyone can read looks by account id.

## Working on it
`npm install`, then `npm test`. `npm run dev` runs it on your computer. In development, Clover uses the
address in `-Dclover.shareServer`.
