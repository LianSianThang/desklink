using System;
using System.IO;
using System.Threading;
using System.Windows.Forms;
using DeskLink.Application;
using DeskLink.Domain;
using DeskLink.Infrastructure;
using DeskLink.Presentation;

namespace DeskLink
{
    internal static class Program
    {
        [STAThread]
        private static void Main()
        {
            System.Windows.Forms.Application.EnableVisualStyles();
            System.Windows.Forms.Application.SetCompatibleTextRenderingDefault(false);
            System.Windows.Forms.Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
            System.Windows.Forms.Application.ThreadException += delegate(object sender, ThreadExceptionEventArgs args)
            {
                ShowFatal(args.Exception);
            };
            AppDomain.CurrentDomain.UnhandledException += delegate(object sender, UnhandledExceptionEventArgs args)
            {
                ShowFatal(args.ExceptionObject as Exception);
            };

            var settingsStore = new JsonSettingsStore();
            var api = new RelayApiClient();
            var account = new AccountService(api, settingsStore);
            var platform = new WindowsPlatform();

            string startupError = null;
            string helperPath;
            try
            {
                helperPath = HelperLocator.Find();
            }
            catch (Exception error)
            {
                startupError = error.Message;
                helperPath = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "RemoteHelper.exe");
            }

            IRelayConnection relay = new RelayAgentConnection();
            ICaptureSource capture = new HelperCaptureSource(helperPath);
            IInputInjector input = new HelperInputInjector(helperPath);
            IAppCatalog catalog = new StartMenuAppCatalog();

            using (var host = new HostService(relay, api, capture, input, catalog, platform, account.Settings))
            {
                TryRestore(account, ref startupError);
                if (!EnsureSignedIn(account, platform, ref startupError)) return;

                while (true)
                {
                    MainForm main;
                    try
                    {
                        main = new MainForm(account, host, platform);
                    }
                    catch (Exception error)
                    {
                        ShowFatal(error);
                        return;
                    }

                    using (main)
                    {
                        System.Windows.Forms.Application.Run(main);
                    }

                    if (!main.LoggedOut) break;
                    if (!EnsureSignedIn(account, platform, ref startupError)) break;
                }
            }
        }

        /// <summary>
        /// Uses the locally stored account token so a previously signed-in PC can
        /// start hosting without asking for the password every launch.
        /// </summary>
        private static void TryRestore(AccountService account, ref string startupError)
        {
            if (!account.HasStoredToken) return;
            try
            {
                account.TryRestoreAsync().GetAwaiter().GetResult();
            }
            catch (RelayApiException error)
            {
                if (error.Status == 401 || error.Status == 403)
                {
                    account.ForgetSession();
                }
                else
                {
                    // A relay outage must not sign the user out; the stored
                    // token is still valid and the host keeps its device key.
                    startupError = "Could not reach the relay: " + error.Message;
                }
            }
            catch (Exception error)
            {
                startupError = "Could not reach the relay: " + error.Message;
            }
        }

        private static bool EnsureSignedIn(
            AccountService account,
            IPlatformActions platform,
            ref string startupError)
        {
            if (account.SignedIn) return true;
            using (var login = new LoginForm(account, platform, startupError))
            {
                startupError = null;
                return login.ShowDialog() == DialogResult.OK;
            }
        }

        private static void ShowFatal(Exception error)
        {
            string message = error == null ? "An unexpected error occurred." : error.Message;
            AppDiagnostics.Write("FATAL " + (error == null ? message : error.ToString()));
            try
            {
                MessageBox.Show(
                    message,
                    "DeskLink",
                    MessageBoxButtons.OK,
                    MessageBoxIcon.Error
                );
            }
            catch
            {
                // The process is already in a bad state; nothing else to do.
            }
        }
    }
}
