using System;
using System.Diagnostics;
using System.IO;
using System.Windows.Forms;

// Optional Windows shortcut. The application itself runs in Java.
internal static class ParkingLauncher
{
    [STAThread]
    private static void Main()
    {
        string root = AppDomain.CurrentDomain.BaseDirectory;
        string java = FindJava();
        if (java == null)
        {
            MessageBox.Show("Install Java 11 or newer and set JAVA_HOME to its folder.",
                "Parking Lot System", MessageBoxButtons.OK, MessageBoxIcon.Information);
            return;
        }
        try
        {
            ProcessStartInfo start = new ProcessStartInfo();
            start.FileName = java;
            start.Arguments = "-jar \"" + Path.Combine(root, "dist", "ParkingLotSystem.jar") + "\"";
            start.WorkingDirectory = root;
            start.UseShellExecute = false;
            start.RedirectStandardError = true;
            start.RedirectStandardOutput = true;
            start.CreateNoWindow = true;
            using (Process server = Process.Start(start))
            {
                string firstLine = server.StandardOutput.ReadLine();
                if (firstLine == null)
                {
                    MessageBox.Show(server.StandardError.ReadToEnd(),
                        "Parking Lot System could not start", MessageBoxButtons.OK, MessageBoxIcon.Error);
                    return;
                }
                Application.EnableVisualStyles();
                Form window = new Form();
                window.Text = "Parking Lot System is running";
                window.Width = 440;
                window.Height = 190;
                window.StartPosition = FormStartPosition.CenterScreen;
                Label status = new Label();
                status.Text = "Your parking dashboard is running.\nhttp://127.0.0.1:8080\n\nClose this window to stop the Java server.";
                status.AutoSize = true;
                status.Left = 28;
                status.Top = 25;
                window.Controls.Add(status);
                Button open = new Button();
                open.Text = "Open dashboard";
                open.Left = 28;
                open.Top = 100;
                open.Width = 140;
                open.Click += delegate { Process.Start(new ProcessStartInfo("http://127.0.0.1:8080") { UseShellExecute = true }); };
                window.Controls.Add(open);
                window.FormClosed += delegate { if (!server.HasExited) server.Kill(); };
                Application.Run(window);
            }
        }
        catch (Exception error)
        {
            MessageBox.Show(error.Message, "Parking Lot System", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private static string FindJava()
    {
        string home = Environment.GetEnvironmentVariable("JAVA_HOME");
        if (!String.IsNullOrEmpty(home) && File.Exists(Path.Combine(home, "bin", "java.exe")))
            return Path.Combine(home, "bin", "java.exe");
        foreach (string entry in (Environment.GetEnvironmentVariable("PATH") ?? "").Split(';'))
        {
            string candidate = Path.Combine(entry.Trim('"'), "java.exe");
            if (File.Exists(candidate)) return candidate;
        }
        string extensions = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".vscode", "extensions");
        if (Directory.Exists(extensions))
        {
            foreach (string extension in Directory.GetDirectories(extensions, "redhat.java-*"))
            {
                string runtimes = Path.Combine(extension, "jre");
                if (!Directory.Exists(runtimes)) continue;
                foreach (string runtime in Directory.GetDirectories(runtimes))
                {
                    string candidate = Path.Combine(runtime, "bin", "java.exe");
                    if (File.Exists(candidate)) return candidate;
                }
            }
        }
        return null;
    }
}
