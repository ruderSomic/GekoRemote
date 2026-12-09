using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;

namespace GekoRdpHost
{
    internal static class NativeMethods
    {
        public const int GWL_STYLE = -16;
        public const long WS_POPUP = 0x80000000L;
        public const long WS_CHILD = 0x40000000L;
        public const long WS_CLIPSIBLINGS = 0x04000000L;
        public const long WS_CLIPCHILDREN = 0x02000000L;
        public const uint PW_RENDERFULLCONTENT = 0x00000002;

        [DllImport("user32.dll")]
        public static extern bool SetProcessDPIAware();

        [DllImport("user32.dll", SetLastError = true)]
        public static extern IntPtr SetParent(IntPtr hWndChild, IntPtr hWndNewParent);

        [DllImport("user32.dll", SetLastError = true)]
        public static extern bool MoveWindow(IntPtr hWnd, int x, int y, int width, int height, bool repaint);

        [DllImport("user32.dll", SetLastError = true)]
        public static extern IntPtr GetWindowLongPtr(IntPtr hWnd, int nIndex);

        [DllImport("user32.dll", SetLastError = true)]
        public static extern IntPtr SetWindowLongPtr(IntPtr hWnd, int nIndex, IntPtr dwNewLong);

        [DllImport("user32.dll", SetLastError = true)]
        public static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
    }

    internal sealed class RdpAxHost : AxHost
    {
        public RdpAxHost(string clsid) : base(clsid) { }

        public object OcxInstance
        {
            get { return this.GetOcx(); }
        }
    }

    internal sealed class RdpHostForm : Form
    {
        private readonly RdpAxHost _axHost;
        private readonly System.Windows.Forms.Timer _stateTimer;
        private IntPtr _parentHwnd = IntPtr.Zero;
        private int _targetX;
        private int _targetY;
        private int _targetW = 800;
        private int _targetH = 600;
        private string _server = "";
        private int _port = 3389;
        private string _user = "";
        private string _password = "";
        private int _lastConnectedState = -1;
        private bool _connectInitiated;

        public RdpHostForm(string clsid)
        {
            FormBorderStyle = FormBorderStyle.None;
            ShowInTaskbar = false;
            StartPosition = FormStartPosition.Manual;
            Opacity = 0;
            BackColor = Color.FromArgb(15, 23, 42);

            _axHost = new RdpAxHost(clsid)
            {
                Dock = DockStyle.Fill
            };
            Controls.Add(_axHost);

            _stateTimer = new System.Windows.Forms.Timer { Interval = 350 };
            _stateTimer.Tick += (s, e) => PollConnectionState();
        }

        public void ConfigureAndConnect(
            string server,
            int port,
            string user,
            string password,
            IntPtr parentHwnd,
            int x,
            int y,
            int w,
            int h)
        {
            _server = server ?? "";
            _port = port > 0 ? port : 3389;
            _user = user ?? "";
            _password = password ?? "";
            _parentHwnd = parentHwnd;
            _targetX = x;
            _targetY = y;
            _targetW = Math.Max(100, w);
            _targetH = Math.Max(100, h);

            AttachToParent();
            ApplyBounds(_targetX, _targetY, _targetW, _targetH);
            StartRdpSession();
        }

        public void ApplyBounds(int x, int y, int w, int h)
        {
            _targetX = x;
            _targetY = y;
            _targetW = Math.Max(100, w);
            _targetH = Math.Max(100, h);
            if (!IsHandleCreated) return;

            NativeMethods.MoveWindow(Handle, _targetX, _targetY, _targetW, _targetH, true);
            UpdateRemoteDisplaySize(_targetW, _targetH);
        }

        public void SetHostVisible(bool visible)
        {
            Visible = visible;
            if (visible)
            {
                ApplyBounds(_targetX, _targetY, _targetW, _targetH);
            }
        }

        public void ReconnectSession()
        {
            try
            {
                dynamic rdp = _axHost.OcxInstance;
                int state = Convert.ToInt32(rdp.Connected);
                if (state != 0)
                {
                    rdp.Disconnect();
                }
            }
            catch { }

            StartRdpSession();
        }

        public void CaptureScreenshot(string outputPath)
        {
            try
            {
                int w = Math.Max(1, ClientSize.Width);
                int h = Math.Max(1, ClientSize.Height);
                using (var bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb))
                {
                    bool captured = false;
                    using (var g = Graphics.FromImage(bmp))
                    {
                        IntPtr hdc = g.GetHdc();
                        try
                        {
                            IntPtr targetHandle = _axHost.IsHandleCreated ? _axHost.Handle : Handle;
                            captured = NativeMethods.PrintWindow(targetHandle, hdc, NativeMethods.PW_RENDERFULLCONTENT);
                            if (!captured)
                            {
                                captured = NativeMethods.PrintWindow(Handle, hdc, 0);
                            }
                        }
                        finally
                        {
                            g.ReleaseHdc(hdc);
                        }

                        if (!captured)
                        {
                            Point screenPt = PointToScreen(Point.Empty);
                            g.CopyFromScreen(screenPt.X, screenPt.Y, 0, 0, new Size(w, h));
                        }
                    }

                    string dir = Path.GetDirectoryName(outputPath);
                    if (!string.IsNullOrEmpty(dir))
                    {
                        Directory.CreateDirectory(dir);
                    }
                    bmp.Save(outputPath, ImageFormat.Png);
                }
                Emit("SCREENSHOT_OK:" + outputPath);
            }
            catch (Exception ex)
            {
                Emit("ERROR:No se pudo capturar la vista: " + ex.Message);
            }
        }

        public void ShutdownHost()
        {
            _stateTimer.Stop();
            try
            {
                dynamic rdp = _axHost.OcxInstance;
                int state = Convert.ToInt32(rdp.Connected);
                if (state != 0)
                {
                    rdp.Disconnect();
                }
            }
            catch { }

            Close();
            Application.ExitThread();
        }

        private void AttachToParent()
        {
            if (_parentHwnd == IntPtr.Zero || !IsHandleCreated) return;

            long style = NativeMethods.GetWindowLongPtr(Handle, NativeMethods.GWL_STYLE).ToInt64();
            style &= ~NativeMethods.WS_POPUP;
            style |= NativeMethods.WS_CHILD | NativeMethods.WS_CLIPSIBLINGS | NativeMethods.WS_CLIPCHILDREN;
            NativeMethods.SetWindowLongPtr(Handle, NativeMethods.GWL_STYLE, new IntPtr(style));
            NativeMethods.SetParent(Handle, _parentHwnd);
            Opacity = 1;
        }

        private void StartRdpSession()
        {
            try
            {
                if (!_axHost.IsHandleCreated)
                {
                    _axHost.CreateControl();
                }

                dynamic rdp = _axHost.OcxInstance;
                rdp.Server = _server;
                if (!string.IsNullOrWhiteSpace(_user))
                {
                    rdp.UserName = _user;
                }

                rdp.DesktopWidth = _targetW;
                rdp.DesktopHeight = _targetH;
                rdp.ColorDepth = 32;

                try
                {
                    dynamic adv = rdp.AdvancedSettings2;
                    adv.RDPPort = _port;
                    adv.SmartSizing = true;
                    adv.RedirectClipboard = true;
                    adv.AuthenticationLevel = 2;
                    if (!string.IsNullOrEmpty(_password))
                    {
                        adv.ClearTextPassword = _password;
                    }
                }
                catch { }

                try
                {
                    dynamic adv7 = rdp.AdvancedSettings7;
                    adv7.EnableCredSspSupport = true;
                }
                catch { }

                _connectInitiated = true;
                _lastConnectedState = -1;
                rdp.Connect();
                _stateTimer.Start();
                Emit("READY:" + Handle.ToInt64());
            }
            catch (Exception ex)
            {
                Emit("ERROR:" + ex.Message);
            }
        }

        private void UpdateRemoteDisplaySize(int w, int h)
        {
            try
            {
                dynamic rdp = _axHost.OcxInstance;
                int state = Convert.ToInt32(rdp.Connected);
                if (state == 1)
                {
                    try
                    {
                        rdp.UpdateSessionDisplaySettings((uint)w, (uint)h, (uint)w, (uint)h, 0u, 100u, 100u);
                    }
                    catch { }
                }
            }
            catch { }
        }

        private void PollConnectionState()
        {
            if (!_connectInitiated) return;
            try
            {
                dynamic rdp = _axHost.OcxInstance;
                int state = Convert.ToInt32(rdp.Connected);
                if (state != _lastConnectedState)
                {
                    _lastConnectedState = state;
                    if (state == 1)
                    {
                        Emit("CONNECTED");
                    }
                    else if (state == 0)
                    {
                        Emit("DISCONNECTED");
                    }
                }
            }
            catch { }
        }

        private static void Emit(string line)
        {
            Console.Out.WriteLine(line);
            Console.Out.Flush();
        }
    }

    internal static class Program
    {
        private static string ResolveMsTscAxClsid()
        {
            var type = Type.GetTypeFromProgID("MsTscAx.MsTscAx");
            if (type != null && type.GUID != Guid.Empty)
            {
                return type.GUID.ToString("B");
            }
            return "{8B918B82-7985-4C24-89DF-C33AD2BBFBCD}";
        }

        [STAThread]
        private static void Main()
        {
            NativeMethods.SetProcessDPIAware();
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);

            string clsid = ResolveMsTscAxClsid();
            var form = new RdpHostForm(clsid);
            form.CreateControl();
            var unusedHandle = form.Handle;

            var readerThread = new Thread(() => RunCommandLoop(form))
            {
                IsBackground = true,
                Name = "stdin-command-loop"
            };
            readerThread.Start();

            Application.Run(form);
        }

        private static void RunCommandLoop(RdpHostForm form)
        {
            string server = "";
            int port = 3389;
            string user = "";
            string password = "";
            IntPtr parentHwnd = IntPtr.Zero;
            int x = 0, y = 0, w = 800, h = 600;

            string line;
            while ((line = Console.In.ReadLine()) != null)
            {
                if (line.StartsWith("SERVER="))
                {
                    server = line.Substring("SERVER=".Length).Trim();
                }
                else if (line.StartsWith("PORT="))
                {
                    int parsed;
                    if (int.TryParse(line.Substring("PORT=".Length).Trim(), out parsed))
                    {
                        port = parsed;
                    }
                }
                else if (line.StartsWith("USER="))
                {
                    user = line.Substring("USER=".Length).Trim();
                }
                else if (line.StartsWith("PASSWORD_B64="))
                {
                    string b64 = line.Substring("PASSWORD_B64=".Length).Trim();
                    if (!string.IsNullOrEmpty(b64))
                    {
                        password = Encoding.UTF8.GetString(Convert.FromBase64String(b64));
                    }
                }
                else if (line.StartsWith("PARENT="))
                {
                    long raw;
                    if (long.TryParse(line.Substring("PARENT=".Length).Trim(), out raw))
                    {
                        parentHwnd = new IntPtr(raw);
                    }
                }
                else if (line.StartsWith("BOUNDS="))
                {
                    ParseBounds(line.Substring("BOUNDS=".Length), out x, out y, out w, out h);
                }
                else if (line == "CONNECT")
                {
                    form.BeginInvoke((Action)(() =>
                        form.ConfigureAndConnect(server, port, user, password, parentHwnd, x, y, w, h)));
                }
                else if (line.StartsWith("BOUNDS "))
                {
                    int bx, by, bw, bh;
                    if (ParseBounds(line.Substring("BOUNDS ".Length), out bx, out by, out bw, out bh))
                    {
                        form.BeginInvoke((Action)(() => form.ApplyBounds(bx, by, bw, bh)));
                    }
                }
                else if (line.StartsWith("VISIBLE "))
                {
                    bool vis = line.Substring("VISIBLE ".Length).Trim() == "1";
                    form.BeginInvoke((Action)(() => form.SetHostVisible(vis)));
                }
                else if (line == "RECONNECT")
                {
                    form.BeginInvoke((Action)(() => form.ReconnectSession()));
                }
                else if (line.StartsWith("SCREENSHOT_B64 "))
                {
                    string path = Encoding.UTF8.GetString(
                        Convert.FromBase64String(line.Substring("SCREENSHOT_B64 ".Length).Trim()));
                    form.BeginInvoke((Action)(() => form.CaptureScreenshot(path)));
                }
                else if (line == "EXIT")
                {
                    form.BeginInvoke((Action)(() => form.ShutdownHost()));
                    break;
                }
            }
        }

        private static bool ParseBounds(string raw, out int x, out int y, out int w, out int h)
        {
            x = 0; y = 0; w = 800; h = 600;
            var parts = raw.Trim().Split(new[] { ' ' }, StringSplitOptions.RemoveEmptyEntries);
            if (parts.Length != 4) return false;
            return int.TryParse(parts[0], out x)
                && int.TryParse(parts[1], out y)
                && int.TryParse(parts[2], out w)
                && int.TryParse(parts[3], out h);
        }
    }
}
