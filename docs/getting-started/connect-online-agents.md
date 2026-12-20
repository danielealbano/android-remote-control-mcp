# Connect an online agent

Claude.ai, ChatGPT, Gemini and Kimi reach the phone over the internet, so they need the tunnel on and the server running, as in [setting up the phone](setup.md), and you add the phone to them by pasting its public address and approving the login on the phone, with no token to copy, while Claude Code, Claude Desktop and other agents on your computer are covered in [connecting a desktop or coding agent](connect-desktop-and-coding-agents.md).

On the phone, the buttons of the Register with card on the Server tab copy the address and open the page of Claude, ChatGPT or Gemini, after asking to start the server, to turn on OAuth or to restart the server after a change in Settings, Access when one of them is needed, and after waiting for the address while the tunnel has not given it yet.

## Approving a login

When you add the phone to Claude.ai, ChatGPT, Gemini or Kimi, the browser shows a page with a 2-digit code, and on the phone you tap the notification that arrives, or the card on the Server screen, check that the code is the same and tap Approve, which is all the app needs. Settings, Access, Connected clients lists every app you approved, where revoking one disconnects it at once, and since whoever has the address and an approved login controls the phone, approve only the logins you started yourself and stop the tunnel when you no longer need it.

## Claude.ai

Claude.ai adds the phone as a custom connector, which Claude Desktop then shares, and which every plan offers, the Free plan with one connector, as a feature that is currently in beta.

### From a computer

1. Open the [Plugins page](https://claude.ai/plugins) of Claude, choose Add and then Add custom connector.

   ![The Add menu of the Claude Plugins page, open on Add custom connector](../assets/connect/claude-computer/01.png)

2. Enter the address of the phone as the Server URL and choose Continue.

   ![The Add custom connector dialog with the address of the phone and the Continue button](../assets/connect/claude-computer/02.png)

3. Claude detects the OAuth sign-in and suggests a name, which you can change, and you choose Add.

   ![The second step of the dialog with the name of the connector, OAuth detected and the Add button](../assets/connect/claude-computer/03.png)

4. The browser shows a page of the phone with a 2-digit code and waits for your approval.

   ![The page of the phone asking to approve Claude, with the code 58](../assets/connect/claude-computer/04.png)

5. On the phone, tap the notification of the request, or Review on the Server screen.

   ![The notification of the app saying that a connection request is pending, with tap to review](../assets/connect/claude-computer/05.png)

6. Check that the code is the one in the browser and tap Approve.

   ![The approval screen of the app with Claude, the code 58 and the Approve button](../assets/connect/claude-computer/06.png)

7. Back in the browser, Claude confirms that it is connected to the phone.

   ![The message of Claude saying Connected to Android phone](../assets/connect/claude-computer/07.png)

8. In a chat, the tools of the phone are on, and the plus button of the message box, then Plugins and Connectors, lets you switch them off and on.

   ![The connector of the phone switched on in the Connectors menu of a chat](../assets/connect/claude-computer/08.png)

### From the phone

1. On the Server tab, tap Claude on the Register with card, which opens the Add custom connector form of Claude in the browser with the address already filled in, after signing you in to Claude if you are not.

   ![The Register with card on the Server screen, with its Claude button](../assets/connect/claude-phone/01.png)

2. Claude warns that an external link filled in the form, so check that the Server URL is the address of the phone and tap Continue.

   ![The Add custom connector form with the warning about the external link, the address of the phone and the Continue button](../assets/connect/claude-phone/02.png)

3. Claude detects the OAuth sign-in and suggests the name the app sent, which you can change, and you tap Confirm and add.

   ![The second step of the form with the name of the phone, OAuth detected and the Confirm and add button](../assets/connect/claude-phone/03.png)

4. On the page of the new connector, tap Connect.

   ![The page of the new connector, not connected yet, with its Connect button](../assets/connect/claude-phone/04.png)

5. The browser shows the code, and the app a notification of the request, which you tap.

   ![The page of the phone with the code 39, under the notification of the request](../assets/connect/claude-phone/05.png)

6. Check that the code is the same and tap Approve, then go back to the browser.

   ![The approval screen of the app with Claude, the code 39 and the Approve button](../assets/connect/claude-phone/06.png)

7. Claude confirms that it is connected to the phone, whose tools are then on in your chats.

   ![The page of the connector, connected, with the message of Claude saying it is connected to the phone](../assets/connect/claude-phone/07.png)

## ChatGPT

ChatGPT adds the phone as a custom MCP server on [chatgpt.com/plugins](https://chatgpt.com/plugins), from a computer or the browser of a phone since the ChatGPT Android app cannot add one, and if the option is missing, your plan or workspace does not allow it, while once added, the plugin works in the ChatGPT Android app too.

### From a computer

1. Open [chatgpt.com/plugins](https://chatgpt.com/plugins), choose Add and then Add custom MCP server.

   ![The Add menu of the ChatGPT Plugins page, open on Add custom MCP server](../assets/connect/chatgpt-computer/01.png)

2. Enter a name and the address of the phone as the Server URL, keep OAuth, tick I understand and want to continue and choose Create as a plugin.

   ![The Add custom MCP server form filled in with a name, the address of the phone and the box ticked](../assets/connect/chatgpt-computer/02.png)

3. Choose Connect followed by the name of the plugin.

   ![The dialog of the new plugin with its Connect button](../assets/connect/chatgpt-computer/03.png)

4. The browser shows a page of the phone with a 2-digit code and waits for your approval.

   ![The page of the phone asking to approve ChatGPT, with the code 97](../assets/connect/chatgpt-computer/04.png)

5. On the phone, tap the notification of the request, or Review on the Server screen.

   ![The Server screen of the app with 1 pending connection approval and its Review button](../assets/connect/chatgpt-computer/05.png)

6. Check that the code is the one in the browser and tap Approve.

   ![The approval screen of the app with ChatGPT, the code 97 and the Approve button](../assets/connect/chatgpt-computer/06.png)

7. In a chat, type `@` and pick the plugin.

   ![The ChatGPT message box with @Android phone typed and the plugin offered below](../assets/connect/chatgpt-computer/07.png)

### From the phone

1. On the Server tab, tap ChatGPT.com on the Register with card, which copies the address and opens chatgpt.com/plugins in the browser.

   ![The Register with card on the Server screen, with its ChatGPT.com button](../assets/connect/chatgpt-phone/01.png)

2. Tap the plus button.

   ![The ChatGPT Plugins page in the browser of the phone, with the plus button at the top](../assets/connect/chatgpt-phone/02.png)

3. Choose Add custom MCP server.

   ![The menu of the plus button, open on Add custom MCP server](../assets/connect/chatgpt-phone/03.png)

4. Enter a name and paste the address as the Server URL.

   ![The Add custom MCP server form with a name and the pasted address of the phone](../assets/connect/chatgpt-phone/04.png)

5. Keep OAuth, tick I understand and want to continue and tap Create as a plugin.

   ![The bottom of the form with the box ticked and the Create as a plugin button](../assets/connect/chatgpt-phone/05.png)

6. Tap Connect followed by the name of the plugin.

   ![The dialog of the new plugin with its Connect button](../assets/connect/chatgpt-phone/06.png)

7. The browser shows the code, and the app a notification of the request, which you tap.

   ![The page of the phone with the code 22, under the notification of the request](../assets/connect/chatgpt-phone/07.png)

8. Check that the code is the same and tap Approve, then go back to the browser, and in a chat type `@` and pick the plugin, as from a computer.

   ![The approval screen of the app with ChatGPT, the code 22 and the Approve button](../assets/connect/chatgpt-phone/08.png)

## Gemini

Gemini adds the phone as a custom app from [gemini.google.com](https://gemini.google.com), from a computer or the browser of a phone, and it needs a personal Google Account of someone aged 18 or over, Gemini in English and [Gemini History](https://myactivity.google.com/product/gemini) turned on, in the countries where Google offers it.

### From a computer

1. Open the [Connectors page](https://gemini.google.com/customize/connectors) of Gemini and choose Custom.

   ![The Connectors page of Gemini with its Custom button](../assets/connect/gemini-computer/01.png)

2. Enter the address of the phone as the MCP server URL, leave Additional settings as they are and choose Next.

   ![The Connect to an MCP server dialog with the address of the phone and the Next button](../assets/connect/gemini-computer/02.png)

3. Tick I understand and accept the security and privacy risks of connecting this custom app and choose Connect.

   ![The Connect this MCP server dialog with the box ticked and the Connect button](../assets/connect/gemini-computer/03.png)

4. In the Link your Google Account dialog, scroll down and choose Agree and continue.

   ![The bottom of the Google dialog with the Agree and continue button](../assets/connect/gemini-computer/04.png)

5. The browser shows a page of the phone with a 2-digit code and waits for your approval, naming Gemini as Google since the login comes from a Google service.

   ![The page of the phone asking to approve Google, with the code 07](../assets/connect/gemini-computer/05.png)

6. On the phone, tap the notification of the request, or Review on the Server screen.

   ![The notification of the app saying that a connection request is pending, with tap to review](../assets/connect/gemini-computer/06.png)

7. Check that the code is the one in the browser and tap Approve.

   ![The approval screen of the app with Google, the code 07 and the Approve button](../assets/connect/gemini-computer/07.png)

8. Back in the browser, Gemini lists the tools of the phone under the name it suggests, which you can change, and you choose Connect.

   ![The Save your custom app dialog with the name of the app, the tools of the phone and the Connect button](../assets/connect/gemini-computer/08.png)

9. In a chat, type `@` and pick the app.

   ![The Gemini message box with @Android typed and the app offered below](../assets/connect/gemini-computer/09.png)

### From the phone

1. On the Server tab, tap Gemini on the Register with card, which copies the address and opens the Connectors page in the browser.

   ![The Register with card on the Server screen, with its Gemini button](../assets/connect/gemini-phone/01.png)

2. Tap the plus button.

   ![The Connectors page of Gemini in the browser of the phone, with the plus button at the top](../assets/connect/gemini-phone/02.png)

3. Paste the address as the MCP Server URL and tap Next.

   ![The Connect to an MCP server dialog with the pasted address of the phone and the Next button](../assets/connect/gemini-phone/03.png)

4. Scroll down, tick I understand and accept the security and privacy risks of connecting this custom app and tap Connect.

   ![The bottom of the Connect this MCP server dialog with the box ticked and the Connect button](../assets/connect/gemini-phone/04.png)

5. In the Link your Google Account dialog, scroll down and tap Agree and continue.

   ![The bottom of the Google dialog with the Agree and continue button](../assets/connect/gemini-phone/05.png)

6. The browser shows the code, and the app a notification of the request, which you tap.

   ![The page of the phone with the code 34, under the notification of the request](../assets/connect/gemini-phone/06.png)

7. Check that the code is the same and tap Approve, then go back to the browser.

   ![The approval screen of the app with Google, the code 34 and the Approve button](../assets/connect/gemini-phone/07.png)

8. Gemini lists the tools of the phone under the name it suggests, and you tap Connect.

   ![The Save your custom app dialog with the name of the app, the tools of the phone and the Connect button](../assets/connect/gemini-phone/08.png)

9. Gemini confirms that the app is connected and ready to use, and in a chat you type `@` to pick it.

   ![The message of Gemini saying that the app is connected and ready to use](../assets/connect/gemini-phone/09.png)

## Kimi

Kimi wraps the phone in a personal plugin made with Plugin Builder in the Kimi Work desktop app, where you ask for a plugin for this MCP server and give it the address, then install it from Plugins, Personal, approve the login on the phone and pick the plugin in a chat with `/`, following Kimi's help on [creating](https://www.kimi.com/en/help/plugins-and-skills/create) and [using](https://www.kimi.com/en/help/plugins-and-skills/overview) plugins, although these steps have not been tried on a real Kimi account yet.
