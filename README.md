GooplePlay

A GitHub-Powered Android Application Store

GooplePlay is an Android application store that uses GitHub as its catalog, application submission, and distribution infrastructure.

It provides a simple interface for discovering applications, searching the catalog, inspecting APK information, installing applications, and submitting new applications through GitHub Pull Requests.

Unlike traditional application stores, GooplePlay uses GitHub repositories, JSON catalogs, branches, and Pull Requests to manage its application ecosystem.

---

📱 Getting Started

1. Installing GooplePlay

1. Download the GooplePlay APK from the project's Releases or official distribution source.
2. Open the downloaded APK on your Android device.
3. Follow Android's installation prompts.
4. Launch GooplePlay.

Once launched, GooplePlay will attempt to connect to its GitHub-hosted application catalog.

You can browse available applications without connecting your GitHub account.

---

🔑 2. Connecting Your GitHub Account

GitHub connection is primarily needed when you want to submit applications to the store.

To connect:

1. Open GooplePlay.
2. Tap Connect GitHub.
3. Follow the GitHub Device Authorization instructions displayed by the application.
4. Open the official GitHub verification page.
5. Enter the verification code displayed in GooplePlay.
6. Approve the authorization request.
7. Return to GooplePlay.

The application will complete the authentication process and save the authorized session.

When connected, the GitHub button will indicate that your account is connected.

Setting Up the GooplePlay GitHub App

GitHub authentication and GitHub App installation are two separate steps.

To enable repository submission:

1. Tap Connect GitHub.
2. If your account is already connected, open the setup option when needed.
3. Tap Set up GitHub App.
4. GitHub will open the official GooplePlay installation page.
5. Select your GitHub account.
6. Grant GooplePlay access to the required GooplePlay repository.
7. Return to the application.

This setup allows GooplePlay to submit catalog changes through GitHub.

Important: Connecting your GitHub account alone does not automatically install the GitHub App. Both steps may be required for application submissions.

---

⚙️ 3. Setting Up Shizuku

Shizuku provides the privileged Android operations used by GooplePlay for installing and managing applications.

Setup instructions

1. Install Shizuku from its official distribution source.
2. Start the Shizuku service using a supported activation method.
3. Open GooplePlay.
4. Tap Connect Shizuku.
5. Grant the requested permission.
6. Wait until the installer service connects.

When connected, GooplePlay should display:

Shizuku: Connected • Permission granted

You can now use the supported installation and application management features.

Shizuku must remain active for operations that depend on it.

---

🔍 4. Browsing Applications

The main screen displays applications available in the GooplePlay catalog.

Each application card can display:

- Application icon.
- Application name.
- Available version.

Searching for an Application

1. Locate the search field above the application list.
2. Tap the search field.
3. Type the application name.
4. The list filters automatically as you type.

Clear the search field to display the full catalog again.

Refreshing the Catalog

Tap Refresh to retrieve the latest application catalog from GitHub.

---

📦 5. Viewing Application Details

Tap any application card to open its details page.

GooplePlay performs a download-link verification before opening the details.

The application details page displays information about the selected application and checks whether it is already installed.

Depending on the installation state, GooplePlay displays the appropriate actions.

---

⬇️ 6. Installing Applications

Before installing applications, make sure Shizuku is running and connected.

To install:

1. Open the application's details page.
2. Wait for the installation status check.
3. If the application is not installed, the Install button will appear.
4. Tap Install.
5. GooplePlay downloads the APK.
6. Follow the circular progress indicator to monitor the download.
7. The APK is passed to the Shizuku installer service.
8. Wait for the installation result.

After successful installation, GooplePlay updates the available actions.

Download Progress

GooplePlay uses a custom circular progress indicator around the application icon.

The indicator represents the actual downloaded file size when the server provides the required content-length information.

---

📲 7. Managing Installed Applications

When GooplePlay detects that an application is already installed, it displays additional actions.

Open an Application

1. Open the application's details.
2. Tap Open.
3. GooplePlay requests Android to launch the installed application.

Uninstall an Application

1. Open the application's details.
2. Tap Uninstall.
3. Confirm the operation.
4. GooplePlay requests the uninstall operation through Shizuku.

---

🚀 8. Adding a New Application to GooplePlay

One of the most interesting features of GooplePlay is its automated GitHub submission system.

You can submit an application without manually editing the repository's JSON catalog.

Requirements

Before submitting an application, make sure:

- You have connected your GitHub account.
- The GooplePlay GitHub App has the required repository access.
- You have a direct APK download URL hosted on GitHub.

Step 1: Open the Submission Page

1. Launch GooplePlay.
2. Tap + Add App.
3. Enter the direct APK download URL.

Step 2: APK Inspection

GooplePlay downloads the APK temporarily and inspects it.

It extracts information such as:

- Original package name.
- Application version.
- Application icon.

The application can then offer a custom display name.

Changing the display name does not modify the original APK or its internal package name.

Step 3: Submit the Application

After reviewing the extracted information, submit the application.

GooplePlay automatically performs the GitHub operations:

1. Reads the latest commit from the original repository.
2. Creates a new submission branch.
3. Retrieves the latest catalog.
4. Adds the new application entry.
5. Uploads the application icon when available.
6. Commits the changes.
7. Creates a Pull Request.

Step 4: Pull Request Review

The submission is not automatically published to the official catalog.

The repository maintainers can review the Pull Request and decide whether to merge it.

Once merged, the new application becomes available through the catalog.

---

🧩 9. How GooplePlay Works Behind the Scenes

GooplePlay uses GitHub as the foundation of its application management system.

Feature| Implementation
Application catalog| GitHub-hosted JSON
Application icons| GitHub repository files
Application submissions| GitHub Pull Requests
Submission branches| Git branches
Catalog history| Git commits
Developer authentication| GitHub Device Flow
Repository authorization| GitHub App
APK inspection| Android Package Manager
APK installation| Shizuku

Why This Architecture?

Traditional app stores often require dedicated backend servers, databases, and custom submission infrastructure.

GooplePlay takes a different approach by combining existing GitHub features into an application distribution workflow.

GitHub provides repository storage, version history, branch management, authentication, and Pull Request review.

This makes it possible to build a lightweight application catalog and submission platform around infrastructure that already exists.

---

🔐 10. Security and Important Notes

- Download links are validated before downloading.
- HTTPS and GitHub hosting are checked.
- APK redirects are validated.
- APK downloads have size limits.
- Package names are validated.
- Temporary APK files are cleaned up after processing.
- Submitted APK files are not modified or re-signed.
- New catalog submissions go through Pull Request review.
- Shizuku operations require the appropriate user permission.

Only install applications from sources you trust. APK inspection does not guarantee that an application is safe.

---

🛠 Technologies

- Kotlin
- Native Android SDK
- Gradle
- GitHub REST API
- GitHub App integration
- GitHub Device Flow
- JSON
- Shizuku API
- Android Package Manager

---

🎯 Project Vision

GooplePlay explores a different approach to Android application distribution.

Instead of building another traditional app store backend, it transforms GitHub's existing development infrastructure into an application catalog and submission ecosystem.

The project aims to make it easier for independent developers to contribute applications and for users to discover and install them through a straightforward Android interface.

---

This is the hardest project I have ever built — even harder than i.Tube. 🙂
