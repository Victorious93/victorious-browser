package com.victorious.browser.webext.editor

/** A starter script offered when creating a new userscript. */
data class ScriptTemplate(val id: String, val title: String, val description: String, val source: String)

/**
 * Original starter scripts written for Victorious Browser. Every template starts with a
 * placeholder @match for the site `example.invalid` that the user must change, and new scripts
 * are always saved turned off.
 */
object ScriptTemplates {
    private const val PH = "*://example.invalid/*"

    private fun header(name: String, description: String, extra: String = ""): String = buildString {
        append("// ==UserScript==\n")
        append("// @name         ").append(name).append('\n')
        append("// @namespace    victorious.starters\n")
        append("// @version      1.0\n")
        append("// @description  ").append(description).append('\n')
        append("// @match        ").append(PH).append('\n')
        if (extra.isNotEmpty()) append(extra)
        append("// @grant        none\n")
        append("// ==/UserScript==\n\n")
    }

    val all: List<ScriptTemplate> = listOf(
        ScriptTemplate(
            "blank", "Blank", "Just the header, ready for your own code.",
            header("My script", "Describe what this script does") +
                "(function () {\n  'use strict';\n\n  // Your code goes here.\n})();\n",
        ),
        ScriptTemplate(
            "hide-css", "Hide elements by CSS", "Hides page parts that match CSS selectors you list.",
            header("Hide elements by CSS", "Hide page parts by CSS selector") +
                "(function () {\n  'use strict';\n\n  // Add one CSS selector per line.\n" +
                "  const selectors = [\n    '.advert',\n    '#cookie-banner',\n  ];\n\n" +
                "  const style = document.createElement('style');\n" +
                "  style.textContent = selectors.join(', ') + ' { display: none !important; }';\n" +
                "  (document.head || document.documentElement).appendChild(style);\n})();\n",
        ),
        ScriptTemplate(
            "auto-click", "Auto-click a button", "Clicks a button (for example a cookie 'Accept') once it appears.",
            header("Auto-click a button", "Click a button once it shows up", "// @run-at       document-idle\n") +
                "(function () {\n  'use strict';\n\n  // Change this selector to the button you want clicked.\n" +
                "  const buttonSelector = 'button.accept-cookies';\n" +
                "  const deadline = Date.now() + 15000;\n\n" +
                "  const timer = setInterval(() => {\n    const button = document.querySelector(buttonSelector);\n" +
                "    if (button) {\n      button.click();\n      clearInterval(timer);\n" +
                "    } else if (Date.now() > deadline) {\n      clearInterval(timer);\n    }\n  }, 500);\n})();\n",
        ),
        ScriptTemplate(
            "dark-mode", "Dark mode for a site", "Applies dark colours to a site that has no dark theme.",
            header("Dark mode for a site", "Simple dark colours for one site", "// @run-at       document-start\n") +
                "(function () {\n  'use strict';\n\n  const css = `\n    html {\n      filter: invert(1) hue-rotate(180deg) !important;\n" +
                "      background: #ffffff !important;\n    }\n    img, video, picture, canvas, svg, iframe {\n" +
                "      filter: invert(1) hue-rotate(180deg) !important;\n    }\n  `;\n\n" +
                "  const style = document.createElement('style');\n  style.textContent = css;\n" +
                "  (document.head || document.documentElement).appendChild(style);\n})();\n",
        ),
        ScriptTemplate(
            "sticky", "Remove sticky headers", "Stops headers and bars from staying fixed while you scroll.",
            header("Remove sticky headers", "Unstick fixed headers and bars") +
                "(function () {\n  'use strict';\n\n  function unstick() {\n" +
                "    for (const el of document.body.querySelectorAll('*')) {\n" +
                "      const pos = getComputedStyle(el).position;\n" +
                "      if (pos === 'fixed' || pos === 'sticky') {\n        el.style.setProperty('position', 'static', 'important');\n" +
                "      }\n    }\n    document.documentElement.style.setProperty('overflow', 'auto', 'important');\n" +
                "    document.body.style.setProperty('overflow', 'auto', 'important');\n  }\n\n" +
                "  if (document.body) {\n    unstick();\n  }\n" +
                "  window.addEventListener('load', unstick);\n})();\n",
        ),
        ScriptTemplate(
            "log-requests", "Log page requests to console", "Prints the page's fetch and XMLHttpRequest calls to the console.",
            header("Log page requests to console", "Log fetch and XHR calls made by the page", "// @run-at       document-start\n") +
                "(function () {\n  'use strict';\n\n  const page = window;\n\n" +
                "  const originalFetch = page.fetch;\n  if (typeof originalFetch === 'function') {\n" +
                "    page.fetch = function (input, init) {\n" +
                "      const url = typeof input === 'string' ? input : (input && input.url) || String(input);\n" +
                "      const method = (init && init.method) || (input && input.method) || 'GET';\n" +
                "      console.log('[userscript] fetch', method, url);\n" +
                "      return originalFetch.apply(this, arguments);\n    };\n  }\n\n" +
                "  const originalOpen = XMLHttpRequest.prototype.open;\n" +
                "  XMLHttpRequest.prototype.open = function (method, url) {\n" +
                "    console.log('[userscript] xhr', method, url);\n" +
                "    return originalOpen.apply(this, arguments);\n  };\n})();\n",
        ),
    )

    fun byId(id: String): ScriptTemplate = all.first { it.id == id }
}
