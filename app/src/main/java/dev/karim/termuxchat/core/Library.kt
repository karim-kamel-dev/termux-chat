package dev.karim.termuxchat.core

object Library {
    private fun p(n: String, label: String = n, d: String = "") = Param(n, label, d)

    val categories: List<String> = listOf(
        "Files", "System", "Packages", "Network", "Git", "Dev", "Archive", "Termux API", "Termux"
    )

    val commands: List<LibCommand> = listOf(
        // Files
        LibCommand("Files", "List files", "ls -la {path}", listOf(p("path", "Folder", "."))),
        LibCommand("Files", "Where am I", "pwd"),
        LibCommand("Files", "Folder size", "du -sh {path}", listOf(p("path", "Folder", "."))),
        LibCommand("Files", "Free space", "df -h"),
        LibCommand("Files", "Make folder", "mkdir -p {path}", listOf(p("path", "New folder"))),
        LibCommand("Files", "Copy", "cp -r {from} {to}", listOf(p("from", "From"), p("to", "To"))),
        LibCommand("Files", "Move / rename", "mv {from} {to}", listOf(p("from", "From"), p("to", "To"))),
        LibCommand("Files", "Delete file", "rm {path}", listOf(p("path", "File")), confirm = true),
        LibCommand("Files", "Delete folder", "rm -r {path}", listOf(p("path", "Folder")), confirm = true),
        LibCommand("Files", "Show file", "cat {path}", listOf(p("path", "File"))),
        LibCommand("Files", "First lines", "head -n 40 {path}", listOf(p("path", "File"))),
        LibCommand("Files", "Last lines", "tail -n 40 {path}", listOf(p("path", "File"))),
        LibCommand("Files", "Find by name", "find {path} -name {pattern}", listOf(p("path", "Folder", "."), p("pattern", "Name pattern", "*.txt"))),
        LibCommand("Files", "Search text", "grep -rn {text} {path}", listOf(p("text", "Text"), p("path", "Folder", "."))),
        LibCommand("Files", "Edit file (nano)", "nano {path}", listOf(p("path", "File")), terminal = true),
        LibCommand("Files", "Shared storage", "ls ~/storage/shared"),
        LibCommand("Files", "Allow phone storage", "termux-setup-storage", terminal = true),

        // System
        LibCommand("System", "System info", "uname -a"),
        LibCommand("System", "Termux info", "termux-info"),
        LibCommand("System", "Uptime", "uptime"),
        LibCommand("System", "Memory", "free -h"),
        LibCommand("System", "Processes", "ps -ef"),
        LibCommand("System", "Live processes (top)", "top", terminal = true),
        LibCommand("System", "Stop process", "kill {pid}", listOf(p("pid", "Process ID")), confirm = true),
        LibCommand("System", "Date and time", "date"),
        LibCommand("System", "Who am I", "whoami"),
        LibCommand("System", "Environment", "printenv"),

        // Packages
        LibCommand("Packages", "Update all", "pkg update -y && pkg upgrade -y", confirm = true),
        LibCommand("Packages", "Install", "pkg install -y {package}", listOf(p("package", "Package"))),
        LibCommand("Packages", "Search", "pkg search {query}", listOf(p("query", "Search"))),
        LibCommand("Packages", "Show package", "pkg show {package}", listOf(p("package", "Package"))),
        LibCommand("Packages", "Installed", "pkg list-installed"),
        LibCommand("Packages", "Uninstall", "pkg uninstall -y {package}", listOf(p("package", "Package")), confirm = true),

        // Network
        LibCommand("Network", "Wi-Fi info", "termux-wifi-connectioninfo"),
        LibCommand("Network", "My public IP", "curl -sS https://ifconfig.me"),
        LibCommand("Network", "Ping", "ping -c 4 {host}", listOf(p("host", "Host", "8.8.8.8"))),
        LibCommand("Network", "Fetch URL", "curl -sS {url}", listOf(p("url", "URL", "https://"))),
        LibCommand("Network", "Download file", "curl -L -O {url}", listOf(p("url", "URL", "https://"))),
        LibCommand("Network", "SSH", "ssh {target}", listOf(p("target", "user@host")), terminal = true),
        LibCommand("Network", "Start SSH server", "sshd"),
        LibCommand("Network", "Web server here", "python -m http.server {port}", listOf(p("port", "Port", "8000")), terminal = true),

        // Git
        LibCommand("Git", "Status", "git status", ),
        LibCommand("Git", "Log (short)", "git log --oneline -n 15"),
        LibCommand("Git", "Diff", "git diff"),
        LibCommand("Git", "Pull", "git pull"),
        LibCommand("Git", "Clone", "git clone {url}", listOf(p("url", "Repository URL", "https://"))),
        LibCommand("Git", "Commit all", "git add -A && git commit -m {message}", listOf(p("message", "Message"))),
        LibCommand("Git", "Push", "git push", confirm = true),
        LibCommand("Git", "Discard all changes", "git reset --hard", confirm = true),

        // Dev
        LibCommand("Dev", "Install Python", "pkg install -y python"),
        LibCommand("Dev", "Install Node.js", "pkg install -y nodejs"),
        LibCommand("Dev", "Python version", "python --version"),
        LibCommand("Dev", "Run Python file", "python {file}", listOf(p("file", "File", "main.py"))),
        LibCommand("Dev", "Run Node file", "node {file}", listOf(p("file", "File", "index.js"))),
        LibCommand("Dev", "pip install", "pip install {package}", listOf(p("package", "Package"))),
        LibCommand("Dev", "Python shell", "python", terminal = true),

        // Archive
        LibCommand("Archive", "Make .tar.gz", "tar -czf {archive} {path}", listOf(p("archive", "Archive name", "backup.tar.gz"), p("path", "Folder or file"))),
        LibCommand("Archive", "Extract .tar.gz", "tar -xzf {archive}", listOf(p("archive", "Archive"))),
        LibCommand("Archive", "Make .zip", "zip -r {archive} {path}", listOf(p("archive", "Archive name", "backup.zip"), p("path", "Folder or file"))),
        LibCommand("Archive", "Extract .zip", "unzip {archive}", listOf(p("archive", "Archive"))),

        // Termux API (needs the Termux:API app and package)
        LibCommand("Termux API", "Install Termux API tools", "pkg install -y termux-api"),
        LibCommand("Termux API", "Battery", "termux-battery-status"),
        LibCommand("Termux API", "Clipboard: read", "termux-clipboard-get"),
        LibCommand("Termux API", "Clipboard: write", "termux-clipboard-set {text}", listOf(p("text", "Text"))),
        LibCommand("Termux API", "Show toast", "termux-toast {text}", listOf(p("text", "Text"))),
        LibCommand("Termux API", "Notification", "termux-notification -t {title} -c {content}", listOf(p("title", "Title"), p("content", "Text"))),
        LibCommand("Termux API", "Vibrate", "termux-vibrate -d 300"),
        LibCommand("Termux API", "Flashlight", "termux-torch {state}", listOf(p("state", "on or off", "on"))),
        LibCommand("Termux API", "Volume", "termux-volume"),
        LibCommand("Termux API", "Speak text", "termux-tts-speak {text}", listOf(p("text", "Text"))),
        LibCommand("Termux API", "Location", "termux-location"),
        LibCommand("Termux API", "Take photo", "termux-camera-photo {file}", listOf(p("file", "Save as", "~/photo.jpg")), confirm = true),
        LibCommand("Termux API", "Contacts", "termux-contact-list", confirm = true),
        LibCommand("Termux API", "Send SMS", "termux-sms-send -n {number} {text}", listOf(p("number", "Number"), p("text", "Message")), confirm = true),

        // Termux itself
        LibCommand("Termux", "Reload settings", "termux-reload-settings"),
        LibCommand("Termux", "Edit termux.properties", "nano ~/.termux/termux.properties", terminal = true),
        LibCommand("Termux", "Open new session", "bash", terminal = true),
    )

    fun inCategory(category: String): List<LibCommand> = commands.filter { it.category == category }
}
