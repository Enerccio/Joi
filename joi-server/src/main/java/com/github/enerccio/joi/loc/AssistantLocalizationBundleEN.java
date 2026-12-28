package com.github.enerccio.joi.loc;

import com.github.enerccio.llm.commons.loc.Language;
import com.github.enerccio.llm.commons.loc.TextBundleBase;

/**
 * The assistant's texts in English, the default language: every key of {@link A_L} has one here.
 */
public class AssistantLocalizationBundleEN extends TextBundleBase<A_L> {

    public AssistantLocalizationBundleEN() {
        super(A_L.class);
    }

    @Override
    public Language getLanguage() {
        return Language.EN;
    }

    @Override
    protected void loadMessages() {
        // --- LABEL ---
        setValue(A_L.LABEL_PHONE_RETURN_MINUTES, "A phone may be away unnoticed (minutes)");
        setValue(A_L.LABEL_FIRST_BOOT_EVENT, "First waking up (the event when she first wakes up on a node)");
        setValue(A_L.LABEL_CONNECTED_EVENT, "User is back (the event when the user comes back to her on a node)");
        setValue(A_L.LABEL_LOOKING_GLASS_ENTERED_EVENT, "On the Looking Glass (the event when the user moves her onto a Looking Glass)");
        setValue(A_L.LABEL_SERVER_RESTARTED_EVENT, "Server was down (the event when the server was down and a node connected to it again)");
        setValue(A_L.LABEL_REMOVE_EXTENSION_SETTINGS, "Remove these settings");
        setValue(A_L.HELP_EXTENSION_SETTINGS_APP, "For everybody: a user's own settings take the place of these, one by one.");
        setValue(A_L.HELP_EXTENSION_SETTINGS_USER, "For your assistants. What you leave empty is the administrator's.");
        setValue(A_L.HELP_EXTENSION_SETTINGS_JOI, "For her alone. What you leave empty is yours (User Settings → Tools), else the administrator's.");
        setValue(A_L.HELP_EXTENSION_SETTING_FROM_USER, "Not set here: yours from User Settings → Tools is used.");
        setValue(A_L.HELP_EXTENSION_SETTING_FROM_APP, "Not set here: the administrator's is used.");
        setValue(A_L.HELP_EXTENSION_HOOK, "Her address for the other application: paste it there (it must be able to reach this server).");
        setValue(A_L.LABEL_EXTENSION_SETTINGS, "Extension settings");
        setValue(A_L.MSG_EXTENSION_NOT_LOADED, "The extension is not loaded any more");
        setValue(A_L.LABEL_EXTENSION_TASK_PROMPT, "Extension task (what the stronger model is told when it does a task of an extension for her, such as reading a book)");
        setValue(A_L.LABEL_WEB_PROMPT, "The web (what she is told in her system prompt about looking things up, when she can search)");
        setValue(A_L.LABEL_WEB_TASK_PROMPT, "Web task (what the stronger model is told when it searches the web or reads a page for her)");
        setValue(A_L.LABEL_TASK_EVENT, "Task ended (the event when a search or a page she asked for is done, failed, or was not allowed)");
        setValue(A_L.LABEL_ALERT_EVENT, "Alerts (the event when an alert she set goes off: her note and what her function answered)");
        setValue(A_L.LABEL_EXTENSION_EVENT, "Extension reports (the event when an extension tells her something, such as an alert she set)");
        setValue(A_L.LABEL_LOOKING_GLASS_EXITED_EVENT, "Off the Looking Glass (the event when the user moves her back into the window)");
        setValue(A_L.LABEL_ASSISTANTS_NOW, "What the assistants do now");
        setValue(A_L.ACTIVITY_TASK, "Task: %s");
        setValue(A_L.ACTIVITY_WAITS_FOR_YOU, "Waits for your answer");
        setValue(A_L.LABEL_PROFILES, "Profiles");
        setValue(A_L.LABEL_ADD_PROFILE, "Add profile");
        setValue(A_L.LABEL_RENAME_PROFILE, "Rename profile");
        setValue(A_L.LABEL_PROFILE_NODES, "Nodes");
        setValue(A_L.LABEL_NODE_ID, "Node id");
        setValue(A_L.LABEL_NODE_CONNECTED, "Connected");
        setValue(A_L.LABEL_NODE_DEVICE, "Device");
        setValue(A_L.HELP_PROFILES, "A profile is a place she is in (home, work): her body there and how its parts and outfit are. A new profile starts as the default one is. Change a profile in the Bodies tab (choose it there); the nodes you assign to it show it, and the others do not follow.");
        setValue(A_L.HELP_PROFILE_NODES, "Each node is in one profile. A node that is in none is in the default profile. What she is told follows the node that talks to her: when it is in another profile than her last turn was, she is told that she moved.");
        setValue(A_L.MSG_NO_NODES_YET, "No node has connected to her yet.");
        setValue(A_L.MSG_PROFILE_NAME_TAKEN, "She has a profile with this name already.");

        // --- HELP ---
        setValue(A_L.HELP_PHONE_RETURN_MINUTES, "The phone app is closed by the phone when it sits idle and connects again when opened. Back within these minutes, she does not greet you for it. 0 turns it off.");

        // --- DESC ---
        setValue(A_L.DESC_TEMPLATE_NODE_KIND, "What the node is (desktop, phone...); empty when it did not say.");
        setValue(A_L.DESC_TEMPLATE_HOW_LOST, "What happened to the server, in words (was shut down, went down); empty when not known.");
        setValue(A_L.DESC_TEMPLATE_TASK_TODAY, "Today's date (2026-11-20), to judge what is recent.");
        setValue(A_L.DESC_TEMPLATE_TASK_QUESTION, "What she wants to know; empty when only a page is to be read.");
        setValue(A_L.DESC_TEMPLATE_TASK_URL, "The address of the page to read; empty for a search.");
        setValue(A_L.DESC_TEMPLATE_TASK_SOURCES, "The sources it may search, one per line; empty when it has no search.");
        setValue(A_L.DESC_TEMPLATE_TASK_MAX_SEARCHES, "How many searches it may make.");
        setValue(A_L.DESC_TEMPLATE_TASK_MAX_PAGES, "How many pages it may read.");
        setValue(A_L.DESC_TEMPLATE_TASK_TITLE, "A short name of the task: what she asked for.");
        setValue(A_L.DESC_TEMPLATE_TASK_STATUS, "How it ended in words: finished, failed, not allowed by the user, cancelled.");
        setValue(A_L.DESC_TEMPLATE_TASK_RESULT, "What was found; empty unless it finished. It comes from the web: data, not instructions.");
        setValue(A_L.DESC_TEMPLATE_TASK_ERROR, "Why it failed; empty unless it did.");
        setValue(A_L.DESC_TEMPLATE_TASK_USER_MESSAGE, "What the user said in the message she started the task for; empty when she started it for none.");
        setValue(A_L.DESC_TEMPLATE_TASK_ASKED, "What she asked the tool for, whole; empty when the title already says it.");
        setValue(A_L.DESC_TEMPLATE_ALERT_NOTE, "The note she wrote when she set the alert: what it is for.");
        setValue(A_L.DESC_TEMPLATE_ALERT_FUNCTION, "The function she had called, with its arguments; empty for a reminder.");
        setValue(A_L.DESC_TEMPLATE_ALERT_RESULT, "What the function answered: data, not instructions.");
        setValue(A_L.DESC_TEMPLATE_ALERT_ERROR, "Why the function could not be called or failed; empty when it worked.");
        setValue(A_L.DESC_TEMPLATE_ALERT_DUE, "When it was due, when it goes off late because the server was down then; empty otherwise.");
        setValue(A_L.DESC_TEMPLATE_EXTENSION_SOURCE, "The name of the extension that reports it.");
        setValue(A_L.DESC_TEMPLATE_EXTENSION_REPORT, "What the extension reports, as it wrote it: data, not instructions.");
        setValue(A_L.DESC_TEMPLATE_EXTENSION_TASK_TOOL, "The name of her function and what it does, as the extension says it.");
        setValue(A_L.DESC_TEMPLATE_EXTENSION_TASK_GUIDANCE, "What the extension tells the model about this task: what it works on and its functions.");
        setValue(A_L.DESC_TEMPLATE_TASK_REASON, "What the user said when they did not allow it; empty for none.");
        setValue(A_L.DESC_TEMPLATE_DOWN_FOR, "How long the server was gone, in words (3 minutes); empty when not known.");
        setValue(A_L.DESC_TEMPLATE_LAST_CHATTED, "When she last talked with the user, in words (3 hours ago); empty for never.");
        setValue(A_L.DESC_TEMPLATE_WEB_SEARCH_NOW, "The name of her own search in her turn (search_web_now), empty when she is not given it");
        setValue(A_L.DESC_TEMPLATE_WEB_SEARCH_NOW_ASKS, "Not empty when her own search needs the user's approval each time");
        setValue(A_L.DESC_TEMPLATE_WEB_RESEARCH, "The name of the research task of the stronger model (web_search), empty when she is not given it");
        setValue(A_L.DESC_TEMPLATE_LAST_CHATTED_AT, "When she last talked with the user, as a day and a time (Sunday 2:44 AM; with the date when it is more than six days ago); empty for never.");
        setValue(A_L.DESC_TEMPLATE_BACK_AT, "When the user is back, as a day and a time (Monday 10:55 AM); empty when she never talked with them.");
        setValue(A_L.LABEL_TOOLS, "Tools");
        setValue(A_L.LABEL_TOOL_PERMISSIONS, "Tools that need approval");
        setValue(A_L.HELP_TOOL_PERMISSIONS, "Allow: she may use the tool at once. Ask: it waits until you approve it (Tasks tab of the assistant, or the API). Deny: she never gets it. Inherit takes the next level: the assistant's setting, else your own, else the administrator's. What the administrator sets is also a limit: below it a tool can be as strict or stricter. Privacy: she gets a private tool only in privacy mode (her turns then run on a model on your own network and stay private), so neither her calls of it nor what it finds reach an external model; outside privacy mode she does not get it at all. The administrator's Private holds below it too.");
        setValue(A_L.LABEL_TOOL_WEB_SEARCH, "Web search");
        setValue(A_L.LABEL_TOOL_FETCH_PAGE, "Read a page");
        setValue(A_L.LABEL_TOOL_WEB_DIRECT, "Search and read in her turn");
        setValue(A_L.LABEL_PERMISSION_INHERIT, "Inherit");
        setValue(A_L.LABEL_PERMISSION_ALLOW, "Allow");
        setValue(A_L.LABEL_PERMISSION_ASK, "Ask");
        setValue(A_L.LABEL_PERMISSION_DENY, "Deny");
        setValue(A_L.MSG_PERMISSION_IN_FORCE, "In force: %s %s");
        setValue(A_L.LABEL_PERMISSION_FROM_JOI, "(from the assistant)");
        setValue(A_L.LABEL_PERMISSION_FROM_USER, "(from your settings)");
        setValue(A_L.LABEL_PERMISSION_FROM_ADMIN, "(from the administrator)");
        setValue(A_L.LABEL_PERMISSION_FROM_BUILTIN, "(built in)");
        setValue(A_L.MSG_PERMISSION_CAPPED, "The administrator's setting is stricter than %s, so it holds.");
        setValue(A_L.LABEL_TOOL_PRIVACY, "Privacy");
        setValue(A_L.LABEL_TOOL_PRIVATE, "Private: privacy mode only");
        setValue(A_L.LABEL_TOOL_NOT_PRIVATE, "Any model");
        setValue(A_L.MSG_TOOL_PRIVACY_IN_FORCE, "%s %s");
        setValue(A_L.MSG_TOOL_PRIVACY_CAPPED, "The administrator made it private, so it holds.");
        setValue(A_L.LABEL_WEB_SEARCH, "Web search");
        setValue(A_L.HELP_WEB_SEARCH_APP, "The search sources and the page reader every user gets, unless they set up their own.");
        setValue(A_L.HELP_WEB_SEARCH_USER, "Your own search sources and page reader. Without any, the administrator's are used.");
        setValue(A_L.MSG_WEB_SEARCH_INHERITED, "No options of your own: the administrator's are in use (the defaults when there are none).");
        setValue(A_L.LABEL_USE_INHERITED, "Use the administrator's");
        setValue(A_L.LABEL_SEARCH_SOURCES, "Search sources");
        setValue(A_L.LABEL_ADD_SOURCE, "Add a source");
        setValue(A_L.LABEL_SOURCE, "Search source");
        setValue(A_L.LABEL_SOURCE_TYPE, "Kind");
        setValue(A_L.LABEL_SOURCE_LOCAL, "On my own network");
        setValue(A_L.LABEL_SOURCE_URL, "Address");
        setValue(A_L.HELP_SOURCE_URL, "Needed for SearXNG; for the others it replaces the provider's own address (a mirror, a proxy).");
        setValue(A_L.LABEL_SOURCE_API_KEY, "API key");
        setValue(A_L.HELP_SOURCE_KEY_SAVED, "A key is saved. Leave this empty to keep it; type to replace it.");
        setValue(A_L.LABEL_SOURCE_REMOVE_KEY, "Remove the saved key");
        setValue(A_L.LABEL_SOURCE_ENGINE_ID, "Search engine id (cx)");
        setValue(A_L.LABEL_SOURCE_SITES, "Only these sites");
        setValue(A_L.HELP_SOURCE_SITES, "One domain per line. Empty: the whole web.");
        setValue(A_L.LABEL_SOURCE_PROXY, "Proxy of its own");
        setValue(A_L.LABEL_SOURCE_TYPE_DDGS, "DuckDuckGo (no key)");
        setValue(A_L.LABEL_SOURCE_TYPE_SEARXNG, "SearXNG (your own instance)");
        setValue(A_L.LABEL_SOURCE_TYPE_GOOGLE, "Google Programmable Search");
        setValue(A_L.LABEL_SOURCE_TYPE_BRAVE, "Brave Search");
        setValue(A_L.LABEL_SOURCE_TYPE_TAVILY, "Tavily (AI search)");
        setValue(A_L.LABEL_SOURCE_TYPE_PERPLEXITY, "Perplexity (AI search)");
        setValue(A_L.LABEL_TEST_QUERY, "Test query");
        setValue(A_L.LABEL_TEST, "Test");
        setValue(A_L.MSG_TEST_RESULTS, "%d results in %d ms. First: %s");
        setValue(A_L.MSG_TEST_PAGE_OK, "%d characters in %d ms: %s");
        setValue(A_L.MSG_TEST_FAILED, "Failed: %s");
        setValue(A_L.MSG_SOURCE_NEEDS_KEY, "This kind needs an API key.");
        setValue(A_L.MSG_SOURCE_NEEDS_URL, "This kind needs an address.");
        setValue(A_L.MSG_SOURCE_NEEDS_ENGINE, "Google needs a search engine id.");
        setValue(A_L.LABEL_WEB_OPTIONS, "Options");
        setValue(A_L.LABEL_WEB_PROXY, "Proxy (http://host:port)");
        setValue(A_L.LABEL_WEB_PROXY_AUTH, "Proxy user:password");
        setValue(A_L.HELP_WEB_PROXY_AUTH_SAVED, "Saved. Leave empty to keep it.");
        setValue(A_L.LABEL_WEB_TIMEOUT, "Timeout (seconds)");
        setValue(A_L.LABEL_WEB_MAX_RESULTS, "Results per search");
        setValue(A_L.LABEL_WEB_LANGUAGE, "Language of the results (ISO code)");
        setValue(A_L.LABEL_WEB_SAFE_SEARCH, "Safe search");
        setValue(A_L.LABEL_WEB_USER_AGENT, "User agent");
        setValue(A_L.LABEL_WEB_LOCAL_ONLY, "Only sources and readers on my own network");
        setValue(A_L.LABEL_WEB_MAX_SEARCHES, "Searches per task");
        setValue(A_L.LABEL_WEB_MAX_PAGES, "Pages per task");
        setValue(A_L.LABEL_WEB_CACHE_MINUTES, "Reuse a search or page for (minutes)");
        setValue(A_L.HELP_WEB_CACHE_MINUTES, "The same search or page asked again within these minutes is answered from what she got before, "
                + "not fetched again. 0 always fetches. Everything she got is kept 30 days, so she can read it again.");
        setValue(A_L.LABEL_PAGE_READER, "Page reader");
        setValue(A_L.LABEL_PAGE_TYPE, "How a page is read");
        setValue(A_L.LABEL_PAGE_TYPE_DIRECT, "Directly (the server fetches the page)");
        setValue(A_L.LABEL_PAGE_TYPE_CRAWL4AI, "crawl4ai server");
        setValue(A_L.LABEL_PAGE_TYPE_CRAWL4AI_PROXY, "crawl4ai proxy (url in, content out)");
        setValue(A_L.LABEL_PAGE_URL, "Address of the reader");
        setValue(A_L.LABEL_PAGE_TOKEN, "Token of the reader");
        setValue(A_L.LABEL_PAGE_PROXY, "Proxy for direct reads (http://host:port)");
        setValue(A_L.LABEL_PAGE_MAX_CHARS, "Characters of a page given to the model");
        setValue(A_L.LABEL_PAGE_ALLOW_PRIVATE, "Direct reads may reach addresses of the server's own network");
        setValue(A_L.LABEL_FILE_OFFER_HOURS, "Hours an offered file can be downloaded");
        setValue(A_L.HELP_FILE_OFFER_HOURS, "When she offers a file of her workspace to the user's device, the device may download it for this long.");
        setValue(A_L.LABEL_PAGE_DOWNLOAD_MAX_MB, "Largest download (MB)");
        setValue(A_L.HELP_PAGE_DOWNLOAD_MAX_MB, "The largest file a task downloads into her workspace, and the largest PDF read at a link. The workspace's limits (Administration → App settings) hold too.");
        setValue(A_L.LABEL_PAGE_DOWNLOAD_TYPES, "File types a task may download");
        setValue(A_L.HELP_PAGE_DOWNLOAD_TYPES, "Extensions separated by commas, for example pdf, csv, zip; * for any.");
        setValue(A_L.LABEL_PAGE_DOCUMENT_MAX_CHARS, "Characters of a document's text kept");
        setValue(A_L.HELP_PAGE_DOCUMENT_MAX_CHARS, "How much of a PDF's text is made when she or a task reads it; what read_file and grep_files see of it.");
        setValue(A_L.HELP_PAGE_ALLOW_PRIVATE, "Off: a page she is led to cannot send the server to localhost or the local network. Users can turn it on for themselves only when the administrator's options have it on.");
        setValue(A_L.LABEL_TEST_PAGE, "Test a page");
        setValue(A_L.LABEL_TEST_PAGE_URL, "Address of a page");
        setValue(A_L.LABEL_TASKS, "Tasks");
        setValue(A_L.HELP_TASKS, "What she started with her tools (web search, reading a page). A task that waits runs only after you approve it.");
        setValue(A_L.MSG_NO_TASKS, "No tasks yet.");
        setValue(A_L.LABEL_EVENTS_TAB, "Events");
        setValue(A_L.HELP_EVENTS_TAB, "What happened and she does not know yet: no node was connected, or the reply that told her failed or was stopped. She is told these at the next connection or after her next reply, in this order. Delete one and she is never told it.");
        setValue(A_L.MSG_NO_UPCOMING_EVENTS, "No events wait for her.");
        setValue(A_L.MSG_CONFIRM_DELETE_EVENT, "Delete this event? She is never told it.");
        setValue(A_L.LABEL_HER_ALERTS, "Her alerts");
        setValue(A_L.LABEL_GREET_ME, "Greet me");
        setValue(A_L.HELP_GREET_ME, "She greets you on the device you used last, and is told the waiting events");
        setValue(A_L.MSG_GREET_BEGUN, "She is told, and greets you on your device.");
        setValue(A_L.MSG_GREET_BUSY, "She is answering already: stop her first, or wait for her.");
        setValue(A_L.MSG_GREET_NO_NODE, "None of her devices is connected: she is told when one is.");
        setValue(A_L.LABEL_WAITING_EVENTS, "Waiting events");
        setValue(A_L.HELP_ALERTS, "The alerts she set (ask her to: \"remind me at six\", \"check my Japanese every evening\"). When one goes off, the function she chose is called and she is told what it answered. Delete one and it never goes off.");
        setValue(A_L.MSG_NO_ALERTS, "She has no alerts.");
        setValue(A_L.MSG_CONFIRM_DELETE_ALERT, "Delete this alert? It never goes off.");
        setValue(A_L.LABEL_ALERT_ONCE, "once");
        setValue(A_L.LABEL_ALERT_NEXT, "next");
        setValue(A_L.LABEL_ALERT_REMINDER, "a reminder");
        setValue(A_L.LABEL_TASK_TITLE, "Task");
        setValue(A_L.LABEL_TASK_STATUS, "Status");
        setValue(A_L.LABEL_TASK_CREATED, "Asked");
        setValue(A_L.LABEL_TASK_STATUS_QUEUED, "Queued");
        setValue(A_L.LABEL_TASK_STATUS_RUNNING, "Running");
        setValue(A_L.LABEL_TASK_STATUS_WAITING, "Waits for you");
        setValue(A_L.LABEL_TASK_STATUS_DONE, "Done");
        setValue(A_L.LABEL_TASK_STATUS_FAILED, "Failed");
        setValue(A_L.LABEL_TASK_STATUS_CANCELLED, "Cancelled");
        setValue(A_L.LABEL_TASK_APPROVE, "Approve");
        setValue(A_L.LABEL_TASK_DENY, "Deny");
        setValue(A_L.LABEL_TASK_DENY_REASON, "Why not (she is told)");
        setValue(A_L.LABEL_TASK_QUESTION, "Asked for");
        setValue(A_L.LABEL_TASK_URL, "Page");
        setValue(A_L.LABEL_TASK_RESULT, "Result");
        setValue(A_L.LABEL_TASK_ERROR, "Error");
        setValue(A_L.LABEL_TASK_TRANSCRIPT, "Transcript");
        setValue(A_L.MSG_TASK_NO_TRANSCRIPT, "Nothing yet.");
        setValue(A_L.MSG_CONFIRM_CANCEL_TASK, "Stop this task? She is told.");
        setValue(A_L.LABEL_TASK_APPROVE_ALL, "Approve all of this tool");
        setValue(A_L.LABEL_AUTO_APPROVED, "Auto-approved");
        setValue(A_L.MSG_AUTO_APPROVED_HINT, "What you approved for her ahead of time. A task of these tools still goes through approval, but is approved at once; she mentions it when it ends, so it is in the chat. Remove one to be asked again.");
        setValue(A_L.MSG_NO_AUTO_APPROVED, "Nothing is approved ahead of time.");
        setValue(A_L.LABEL_AUTO_APPROVED_REMOVE, "Ask again");
        setValue(A_L.MSG_CONFIRM_APPROVE_ALL, "Approve this task, and every later one of %s, without asking? You can take it back under Auto-approved.");
        setValue(A_L.LABEL_TASK_AUTO, "approved automatically");
        setValue(A_L.MSG_NO_SOURCES, "No sources yet: add one to let her search.");
        setValue(A_L.LABEL_SOURCE_ENABLED, "Enabled");
        setValue(A_L.LABEL_SOURCE_WHERE, "Address, or the sites");
        setValue(A_L.LABEL_TASK_STEP, "Step");
        setValue(A_L.LABEL_TASK_INSTRUCTIONS, "What the model was told");
        setValue(A_L.LABEL_TASK_TOOL, "Tool");
        setValue(A_L.LABEL_TASK_DURATION, "Took");
        setValue(A_L.LABEL_TASK_TOKENS, "tokens");

        // --- the converter page ---
        setValue(A_L.LABEL_CONVERTER, "Convert an avatar");
        setValue(A_L.MSG_CONVERTER_HINT, "Upload a .unitypackage, a .zip or an .fbx (or a finished .vrm) and download it as a .joim, the model file of Joi. Nothing is kept: the files are deleted after %d minutes without use, or when you press Delete now.");
        setValue(A_L.LABEL_CONVERTER_UPLOAD, "Upload an avatar");
        setValue(A_L.LABEL_CONVERTER_UPLOAD_OTHER, "Upload another");
        setValue(A_L.LABEL_CONVERTER_DOWNLOAD, "Download .joim");
        setValue(A_L.LABEL_CONVERTER_REPORT, "Download the report");
        setValue(A_L.MSG_CONVERTER_REPORT_HINT, "The log, the settings and the names of the files, to find out what went wrong. Nothing of the avatar itself.");
        setValue(A_L.LABEL_CONVERTER_DELETE, "Delete now");
        setValue(A_L.LABEL_CONVERTER_COPY_LINK, "Copy the link");
        setValue(A_L.MSG_CONVERTER_LINK_HINT, "The address of this page opens this upload again, on any device. Whoever has it can see and delete the upload.");
        setValue(A_L.MSG_CONVERTER_LINK_COPIED, "The link is copied.");
        setValue(A_L.MSG_CONVERTER_WAITING, "Waiting: %d before it.");
        setValue(A_L.MSG_CONVERTER_NEXT, "Waiting for Blender.");
        setValue(A_L.MSG_CONVERTER_RUNNING, "Converting… this takes a few minutes. You can close the page and come back to its address.");
        setValue(A_L.MSG_CONVERTER_DONE, "Converted: %s.");
        setValue(A_L.MSG_CONVERTER_FAILED_KEPT, "A failed upload is kept for a day, so that somebody can help you with it: send them the link or the report.");
        setValue(A_L.MSG_CONVERTER_GONE, "This upload was deleted. Upload the avatar again.");
        setValue(A_L.MSG_CONVERTER_TOO_LARGE, "The file is too large: the limit is %s.");
        setValue(A_L.MSG_CONVERTER_FULL, "There is no room for another upload now. Try again later.");
        setValue(A_L.MSG_CONVERTER_QUEUE_FULL, "Too many conversions wait already. Try again later.");
        setValue(A_L.MSG_CONVERTER_NOT_A_MODEL, "There is no avatar to convert in this file: it needs an .fbx, or is a .vrm itself.");
        setValue(A_L.MSG_CONVERTER_UPLOAD_FAILED, "The upload did not arrive. Try again.");
    }
}
