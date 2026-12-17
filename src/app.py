"""Local Windows screen-to-chess-move desktop prototype."""
import ctypes
from concurrent.futures import ThreadPoolExecutor
import logging
from logging.handlers import RotatingFileHandler
from pathlib import Path
import queue
import sys
import tkinter as tk
from tkinter import filedialog, messagebox, simpledialog, ttk

import chess
from PIL import Image, ImageDraw, ImageGrab, ImageTk
from PIL.PngImagePlugin import PngInfo
from tempfile import NamedTemporaryFile

from game_state import StateTracker, opening_state, parse_game_state, visible_states
from move_engine import suggest, close_engine
from vision import BoardReader, ROOT
from engine_catalog import discover, save_import
from move_preview import render_preview
import threading

BG, PANEL, TEXT, MUTED, ACCENT = "#101722", "#1b2635", "#edf3f9", "#a5b4c7", "#71e0b1"


class GameStateDialog(simpledialog.Dialog):
    def __init__(self, parent, choices):
        self.choices = choices
        super().__init__(parent, "Continue this position")

    def body(self, parent):
        tk.Label(parent, text="Board recognized. Choose your color (bottom of board) and whose turn it is.").pack()
        for orientation, turn in self.choices:
            key = orientation, turn
            who = "My turn" if turn == (orientation == "white") else "Opponent's turn"
            ttk.Button(parent, text=f"I play {orientation.title()}  ·  {who}",
                       command=lambda key=key: self.choose(key)).pack(fill="x", pady=2)
        tk.Label(parent, text="For exact castling and en passant rights, paste PGN or FEN and click OK.").pack(pady=(10, 0))
        self.input = tk.Text(parent, width=60, height=3, wrap="word")
        self.input.pack()
        return self.input

    def choose(self, key):
        self.result = key
        self.cancel()

    def apply(self):
        self.result = self.input.get("1.0", "end").strip()


class AreaPicker(tk.Toplevel):
    def __init__(self, parent, screenshot, callback):
        super().__init__(parent)
        self.callback = callback
        self.start = None
        self.rectangle = None
        self.overrideredirect(True)
        self.attributes("-topmost", True)
        self.geometry(f"{screenshot.width}x{screenshot.height}+0+0")
        self.canvas = tk.Canvas(self, cursor="crosshair", highlightthickness=0)
        self.canvas.pack(fill="both", expand=True)
        self.photo = ImageTk.PhotoImage(screenshot)
        self.canvas.create_image(0, 0, anchor="nw", image=self.photo)
        self.canvas.create_rectangle(0, 0, 650, 60, fill=BG, outline="")
        self.canvas.create_text(20, 20, anchor="nw", text="Drag around the complete board. Esc cancels.", fill=TEXT, font=("Segoe UI", 16))
        self.canvas.bind("<ButtonPress-1>", self.press)
        self.canvas.bind("<B1-Motion>", self.drag)
        self.canvas.bind("<ButtonRelease-1>", self.release)
        self.bind("<Escape>", lambda event: self.finish(None))
        self.focus_force()
        self.grab_set()

    def press(self, event):
        self.start = (event.x, event.y)
        if self.rectangle:
            self.canvas.delete(self.rectangle)
        self.rectangle = self.canvas.create_rectangle(event.x, event.y, event.x, event.y, outline=ACCENT, width=3)

    def drag(self, event):
        if self.start:
            self.canvas.coords(self.rectangle, *self.start, event.x, event.y)

    def release(self, event):
        if not self.start:
            return
        x, y = self.start
        box = (min(x, event.x), min(y, event.y), max(x, event.x), max(y, event.y))
        if box[2]-box[0] < 160 or box[3]-box[1] < 160:
            return
        if abs((box[2]-box[0])-(box[3]-box[1])) > (box[2]-box[0])*.05:
            messagebox.showinfo("Select a square board", "Select only the complete chess board, including all 64 squares.", parent=self)
            return
        self.finish(box)

    def finish(self, box):
        self.grab_release()
        self.destroy()
        self.callback(box)


class ChessVisionApp:
    def __init__(self, root):
        self.root = root
        self.reader = BoardReader()
        self.profile_path = (Path(sys.executable).parent if getattr(sys, "frozen", False) else ROOT) / "board-theme.png"
        if self.profile_path.is_file():
            try:
                with Image.open(self.profile_path) as reference:
                    self.reader = BoardReader.from_reference(reference, reference.info["bottom"], chess.Board(reference.info["fen"]))
            except (OSError, KeyError, ValueError):
                logging.warning("Could not load saved board theme", exc_info=True)
        self.tracker = StateTracker()
        self.executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix="chess-analysis")
        self.events = queue.Queue()
        self.busy = False
        self.live = False
        self.closed = False
        self.generation = 0
        self.capture_box = None
        self.engines = discover()
        self.selected_engine = tk.StringVar(value=next(iter(self.engines)))
        self.engine_path = self.engines[self.selected_engine.get()]
        self.sync_prompted = False
        self.last_image = None
        self.last_result = None
        self.last_key = None
        self.pending_placement = None
        self.pending_count = 0
        self.orientation = tk.StringVar(value="White at bottom")
        self.side = tk.StringVar(value="Auto")
        self.status = tk.StringVar(value="Ready · screen sharing is off")
        self.move = tk.StringVar(value="—")
        self.move_detail = tk.StringVar(value="Share your board to see your next move.")
        self.engine_label = tk.StringVar(value="Built-in basic engine · offline")
        self.state_note = tk.StringVar(value="Share your board at any point in the game.")
        self.source_label = tk.StringVar(value="No screen is being captured")
        self.recognition_label = tk.StringVar(value="Ready to recognize board pieces")
        self.build_ui()
        self.root.after(20, self.poll)
        self.root.protocol("WM_DELETE_WINDOW", self.close)

    def label(self, parent, text=None, variable=None, size=10, color=TEXT, **kw):
        return tk.Label(parent, text=text, textvariable=variable, bg=parent.cget("bg"), fg=color, font=("Segoe UI", size), **kw)

    def button(self, parent, text, command, primary=False):
        return tk.Button(parent, text=text, command=command, bg=ACCENT if primary else "#2a3a50", fg=BG if primary else TEXT, activebackground="#9aefce" if primary else "#394d68", activeforeground=BG if primary else TEXT, relief="flat", bd=0, padx=12, pady=9, cursor="hand2", font=("Segoe UI", 10, "bold"))

    def build_ui(self):
        root = self.root
        root.title("Chess Vision 6")
        root.attributes("-topmost", True)
        root.configure(bg=BG)
        root.geometry(f"404x740+{max(0, root.winfo_screenwidth()-424)}+40")
        root.resizable(False, False)
        self.label(root, "CHESS VISION", size=18).pack(anchor="w", padx=22, pady=(20, 12))
        bar = tk.Frame(root, bg=BG)
        bar.pack(fill="x", padx=22)
        self.share_button = self.button(bar, "Share screen", self.start_share, primary=True)
        self.share_button.pack(side="left", fill="x", expand=True, padx=(0, 8))
        self.button(bar, "Stop", self.stop).pack(side="left")
        theme_bar = tk.Frame(root, bg=BG)
        theme_bar.pack(fill="x", padx=22, pady=(6, 0))
        self.button(theme_bar, "Select area", self.select_area).pack(side="left")
        self.button(theme_bar, "Learn theme", lambda: self.select_area(True)).pack(side="left", padx=4)
        self.button(theme_bar, "Default theme", self.default_theme).pack(side="left")
        engine_bar = tk.Frame(root, bg=BG)
        engine_bar.pack(fill="x", padx=22, pady=(12, 0))
        style = ttk.Style()
        style.theme_use("clam")
        style.map("TCombobox", fieldbackground=[("readonly", PANEL)], foreground=[("readonly", TEXT)], selectbackground=[("readonly", PANEL)], selectforeground=[("readonly", TEXT)])
        self.engine_combo = ttk.Combobox(engine_bar, textvariable=self.selected_engine, values=list(self.engines), state="readonly", width=23, font=("Segoe UI",10))
        self.engine_combo.pack(side="left",fill="x",expand=True,padx=(0,6))
        self.engine_combo.bind("<<ComboboxSelected>>", self.engine_selected)
        self.button(engine_bar, "Add .exe", self.choose_engine).pack(side="left")
        self.label(root, variable=self.move, size=34, color=ACCENT).pack(anchor="w", padx=22, pady=(10, 0))
        self.label(root, variable=self.move_detail, size=12, wraplength=335, justify="left").pack(anchor="w", padx=22)
        self.label(root, variable=self.status, color=MUTED, size=9, wraplength=335, justify="left").pack(anchor="w", padx=22, pady=(12, 8))
        self.canvas = tk.Canvas(root, width=360, height=360, bg=BG, highlightthickness=0)
        self.canvas.pack(padx=22, pady=(6,0))
        self.canvas.create_text(180,170,text="Your move will appear here",fill=MUTED,font=("Segoe UI",12))
        self.label(root,"Gold = move this piece   •   Cyan = destination",color=MUTED,size=9).pack(pady=(4,8))

    def clear_move(self, detail="Waiting for a clear board."):
        self.move.set("—")
        self.move_detail.set(detail)
        self.last_key = None

    def invalidate(self):
        self.generation += 1
        self.pending_placement = None
        self.pending_count = 0
        self.last_key = None

    def stop(self):
        self.live = False
        self.invalidate()
        if not self.closed:
            self.executor.submit(close_engine)
        self.status.set("Stopped · screen sharing is off")
        self.source_label.set("No screen is being captured")
        self.clear_move("Sharing stopped. Start sharing to get a fresh move.")
        if self.last_image:
            self.draw_board(self.last_image, None)

    def start_share(self):
        self.live = False
        self.invalidate()
        self.capture_box = None
        self.tracker.reset()
        self.sync_prompted = False
        self.clear_move("Looking for the board…")
        self.status.set("Starting screen share…")
        self.root.withdraw()
        generation = self.generation
        self.root.after(260, lambda: self.capture_initial() if generation == self.generation and not self.closed else None)

    def capture_initial(self):
        if self.closed:
            return
        try:
            screen = ImageGrab.grab()
            self.root.deiconify()
            self.live = True
            self.source_label.set("Sharing primary display locally · locating the board")
            self.submit(screen, live=True, detect=True)
        except Exception as error:
            self.root.deiconify()
            self.stop()
            self.status.set(f"Screen capture failed: {error}")

    def default_theme(self):
        self.stop()
        try:
            self.profile_path.unlink(missing_ok=True)
            self.reader = BoardReader()
            self.status.set("Default theme selected. Click Share screen or Select area.")
        except OSError as error:
            self.status.set(str(error))

    def select_area(self, learn=False):
        if learn and not messagebox.askokcancel("Learn board theme",
                "Show a reference board with this piece style, ideally the starting position. "
                "You can use a separate analysis board. Then drag around its 64 squares.", parent=self.root):
            return
        self.stop()
        self.tracker.reset()
        self.sync_prompted = False
        self.root.withdraw()
        self.root.after(600, lambda: self.pick_area(learn))

    def pick_area(self, learn=False):
        if self.closed:
            return
        try:
            screen = ImageGrab.grab()
            def chosen(box):
                self.root.deiconify()
                if box:
                    if learn:
                        self.learn_theme(screen.crop(box))
                        return
                    self.capture_box = box
                    self.live = True
                    self.source_label.set("Sharing selected board area locally")
                    self.submit(screen.crop(box), live=True, detect=False)
            AreaPicker(self.root, screen, chosen)
        except Exception as error:
            self.root.deiconify()
            self.status.set(f"Area selection failed: {error}")

    def learn_theme(self, image):
        white = messagebox.askyesnocancel("Reference orientation", "Are the White pieces at the bottom?", parent=self.root)
        if white is None:
            return
        orientation = "white" if white else "black"
        fen = simpledialog.askstring("Reference position",
                "Use the starting FEN below, or paste the full FEN matching the reference board.",
                initialvalue=chess.STARTING_FEN, parent=self.root)
        if not fen:
            return
        try:
            reader = BoardReader.from_reference(image, orientation, chess.Board(fen))
            meta = PngInfo()
            meta.add_text("bottom", orientation)
            meta.add_text("fen", fen)
            with NamedTemporaryFile(dir=self.profile_path.parent, delete=False) as temp:
                temp_path = Path(temp.name)
            try:
                image.save(temp_path, format="PNG", pnginfo=meta)
                temp_path.replace(self.profile_path)
            finally:
                temp_path.unlink(missing_ok=True)
            self.reader = reader
            self.status.set("Theme saved. Return to your game and click Share screen or Select area.")
        except (ValueError, OSError) as error:
            self.status.set(f"Theme setup failed: {error}")

    def open_image(self):
        filename = filedialog.askopenfilename(title="Open a practice board screenshot", filetypes=[("Images", "*.png *.jpg *.jpeg *.bmp *.webp")])
        if filename:
            self.load_image(Path(filename))

    def demo(self):
        self.load_image(ROOT / "data/raw/starting-position.png")

    def load_image(self, path):
        self.stop()
        try:
            with Image.open(path) as source:
                image = source.convert("RGB")
            self.source_label.set(f"Screenshot · {path.name}")
            self.status.set("Reading screenshot…")
            self.submit(image, live=False, detect=True)
        except Exception as error:
            self.status.set(f"Cannot open screenshot: {error}")

    def submit(self, image, live, detect):
        if self.closed:
            return
        if self.busy:
            requested_generation = self.generation
            self.root.after(250, lambda: self.submit(image, live, detect) if requested_generation == self.generation and not self.closed and (not live or self.live) else None)
            return
        self.busy = True
        generation = self.generation
        orientation = "white" if self.orientation.get().startswith("White") else "black"
        side, engine_path = self.side.get(), self.engine_path
        reader = self.reader

        def work():
            box = None
            try:
                box = reader.detect(image) if detect else None
                board_image = image.crop(box) if box else image
                recognized = reader.read(board_image, orientation)
                recovered = None
                if self.tracker.board is None:
                    candidates = [(ori, recognized if ori == orientation else reader.read(board_image, ori))
                                  for ori in ("white", "black")]
                    early = []
                    for candidate_orientation, candidate in candidates:
                        if not candidate.uncertain:
                            state = opening_state(candidate.board)
                            if state is not None:
                                early.append((candidate_orientation, candidate, state))
                    if len(early) == 1:
                        orientation_local, recognized, recovered = early[0]
                    else:
                        if all(candidate.uncertain for _, candidate in candidates):
                            raise ValueError("Pieces unclear. Keep the board visible, or use Learn theme for a different piece style.")
                        self.events.put(("sync", generation, (board_image, candidates, box, live)))
                        return
                else:
                    orientation_local = orientation
                if recognized.uncertain:
                    raise ValueError("Unclear squares: " + ", ".join(recognized.uncertain[:8]) + ". Wait for animation to finish; check theme and board selection.")
                # Recognized frames are handed to the UI thread for state mutation.
                self.events.put(("recognized", generation, (board_image, recognized, box, live, side, engine_path, orientation_local, recovered)))
            except Exception as error:
                logging.exception("Board recognition failed")
                self.events.put(("error", generation, (str(error), live, box)))
        self.executor.submit(work)

    def poll(self):
        if self.closed:
            return
        try:
            while True:
                event, generation, payload = self.events.get_nowait()
                self.busy = False
                if generation != self.generation:
                    if self.live:
                        self.root.after(250, self.tick)
                    continue
                if event == "error":
                    error, live = payload[:2]
                    if len(payload) > 2 and payload[2]:
                        self.capture_box = payload[2]
                    self.clear_move("No suggestion while the position is uncertain.")
                    self.status.set(error)
                    if self.last_image:
                        self.draw_board(self.last_image, None)
                    if live and self.live:
                        if self.capture_box is None:
                            self.live = False
                            self.source_label.set("Sharing stopped · click Select area to locate the board")
                        else:
                            self.root.after(135, self.tick)
                elif event == "sync":
                    self.on_sync_required(*payload)
                elif event == "recognized":
                    self.on_recognized(*payload)
                elif event == "suggested":
                    board, result, image, key, live = payload
                    if live and self.live:
                        # Recheck the screen before displaying a potentially late move.
                        try:
                            image = ImageGrab.grab(bbox=self.capture_box)
                            current = self.reader.read(image, key[2])
                            if current.uncertain or current.board.board_fen() != board.board_fen():
                                self.clear_move("Board changed. Checking the new position…")
                                self.submit(image, live=True, detect=False)
                                continue
                        except Exception as error:
                            self.clear_move("Unable to verify the current board.")
                            self.status.set(str(error))
                            self.root.after(250, self.tick)
                            continue
                    self.last_key = key
                    self.last_result = result
                    self.show_suggestion(board, result, image)
                    if live and self.live:
                        self.root.after(120, self.tick)
        except queue.Empty:
            pass
        self.root.after(20, self.poll)

    def on_sync_required(self, image, candidates, box, live):
        if box:
            self.capture_box = box
        self.last_image = image
        self.draw_board(image, None)
        choices = visible_states(candidates)
        placement = candidates[0][1].board.board_fen()
        if not choices or (live and placement != self.pending_placement):
            self.pending_placement = placement if choices else None
            self.clear_move("Reading current position…")
            self.status.set("Confirming board stability" if choices else "Check board visibility and theme.")
            if live and self.live:
                self.root.after(90, self.tick)
            return
        if not self.sync_prompted:
            self.sync_prompted = True
            choice = next(iter(choices)) if len(choices) == 1 else GameStateDialog(self.root, choices).result
            if choice:
                try:
                    if isinstance(choice, tuple):
                        orientation, _ = choice
                        state = choices[choice]
                        result = dict(candidates)[orientation]
                    else:
                        state = parse_game_state(choice)
                        matches = [(ori, res) for ori, res in candidates
                                   if not res.uncertain and res.board.board_fen() == state.board_fen()]
                        if len(matches) != 1:
                            raise ValueError("Game data does not match the visible board. Click Share screen to retry.")
                        orientation, result = matches[0]
                    self.tracker.set_fen(state.fen(en_passant="fen"))
                    if isinstance(choice, tuple):
                        self.tracker.note = "Joined mid-game with unknown castling and en passant rights disabled."
                    self.orientation.set("White at bottom" if orientation == "white" else "Black at bottom")
                    if live and self.live:
                        self.pending_placement = None
                        self.root.after(100, self.tick)
                        return
                    self.on_recognized(image, result, box, live, "Auto", self.engine_path, orientation)
                    return
                except ValueError as error:
                    self.status.set(str(error))
            else:
                self.status.set("Click Share screen to resume from the current position.")
            self.live = False
            self.clear_move("Position setup stopped.")

    def on_recognized(self, image, recognized, box, live, side, engine_path, orientation, recovered=None):
        self.orientation.set("White at bottom" if orientation == "white" else "Black at bottom")
        if box:
            self.capture_box = box
        self.last_image = image
        if live and self.last_key and self.last_key[1:] == (engine_path, orientation) and self.last_key[0].split()[0] == recognized.board.board_fen():
            self.root.after(120, self.tick)
            return
        self.recognition_label.set(f"Theme match · max template error {recognized.worst_error:.1%}\nCheck the piece positions in the preview.")
        self.draw_board(image, None)
        placement = recognized.board.board_fen()
        if live:
            if placement != self.pending_placement:
                self.pending_placement, self.pending_count = placement, 1
                self.clear_move("Waiting for a second stable frame…")
                self.status.set("Sharing · confirming board stability")
                self.root.after(75, self.tick)
                return
            self.pending_count += 1
        try:
            if recovered is not None:
                self.tracker.set_fen(recovered.fen(en_passant="fen"))
            board = self.tracker.update(recognized.board, side)
            if not board.is_valid():
                raise ValueError("Recognized board is not a valid standard chess position.")
            self.state_note.set(self.tracker.note)
        except ValueError as error:
            self.clear_move(str(error))
            self.status.set("Board read · game state needs attention")
            if "beyond tracking" in str(error):
                self.tracker.reset()
                self.sync_prompted = False
            if live and self.live:
                self.root.after(1200, self.tick)
            return
        player_color = chess.WHITE if orientation == "white" else chess.BLACK
        if board.turn != player_color and not board.is_game_over():
            self.clear_move("Waiting for the opponent’s move…")
            self.status.set("You are " + ("White" if player_color else "Black") + " · watching the board")
            if live and self.live:
                self.root.after(135, self.tick)
            return
        key = (board.fen(), engine_path, orientation)
        if key == self.last_key and self.last_result:
            self.show_suggestion(board, self.last_result, image)
            if live and self.live:
                self.root.after(135, self.tick)
            return
        self.clear_move("Analysing the recognized position…")
        self.status.set("Sharing · analysing" if live else "Analysing screenshot…")
        self.busy = True
        generation = self.generation
        def analyse():
            try:
                result = suggest(board.copy(stack=True), engine_path, seconds=.35 if isinstance(engine_path, tuple) else .28)
                self.events.put(("suggested", generation, (board, result, image, key, live)))
            except Exception as error:
                logging.exception("Move analysis failed")
                self.events.put(("error", generation, (f"Engine failed: {error}", live)))
        self.executor.submit(analyse)

    def tick(self):
        if not self.live or self.closed or self.busy:
            return
        try:
            image = ImageGrab.grab(bbox=self.capture_box)
            self.source_label.set("Sharing board region locally · Stop ends capture")
            self.submit(image, live=True, detect=self.capture_box is None)
        except Exception as error:
            self.stop()
            self.status.set(f"Screen capture failed: {error}")

    def show_suggestion(self, board, result, image):
        if result.move:
            self.move.set(board.san(result.move))
            self.move_detail.set(f"{chess.piece_name(board.piece_at(result.move.from_square).piece_type).title()}  {chess.square_name(result.move.from_square)} → {chess.square_name(result.move.to_square)}" + (f" · promote to {chess.piece_name(result.move.promotion)}" if result.move.promotion else "") + f"\n{'White' if board.turn else 'Black'} to move")
        else:
            self.move.set("Finished")
            self.move_detail.set(f"Result: {board.result()}")
        detail = f" · depth {result.depth}" if result.depth else ""
        self.engine_label.set(result.engine + detail)
        self.status.set(f"Sharing · {result.engine}" if self.live else "Screenshot analysed · screen sharing is off")
        self.draw_board(image, result.move)

    def draw_board(self, image, move):
        orientation = "white" if self.orientation.get().startswith("White") else "black"
        preview = render_preview(image, move, orientation)
        self.preview_photo = ImageTk.PhotoImage(preview)
        self.canvas.delete("all")
        self.canvas.create_image(0, 0, image=self.preview_photo, anchor="nw")

    def engine_selected(self, event=None):
        self.engine_path = self.engines[self.selected_engine.get()]
        self.engine_label.set(self.selected_engine.get())
        self.settings_changed()

    def settings_changed(self, event=None, reset=False):
        self.invalidate()
        if reset:
            self.tracker.reset()
        self.clear_move("Settings changed. Reading the board again…")
        if self.live:
            self.root.after(150, self.tick)
        elif self.last_image:
            self.submit(self.last_image.copy(), live=False, detect=False)

    def choose_engine(self):
        path = filedialog.askopenfilename(title="Select a trusted UCI engine .exe (keep weights/DLLs beside it)", filetypes=[("Windows executable", "*.exe")])
        if path:
            name = "Imported: " + Path(path).stem
            self.engines[name] = str(Path(path).resolve())
            self.engine_combo.configure(values=list(self.engines))
            self.selected_engine.set(name)
            try:
                save_import(name, path)
            except OSError:
                pass
            self.engine_selected()

    def use_basic(self):
        self.engine_path = None
        self.engine_label.set("Built-in basic engine · offline")
        self.settings_changed()

    def reset_state(self):
        self.tracker.reset()
        self.invalidate()
        self.state_note.set(self.tracker.note)
        self.clear_move("State reset. Use Auto from the starting board, or select the turn.")
        if self.live:
            self.root.after(75, self.tick)

    def load_fen(self):
        fen = simpledialog.askstring("Exact game state", "Paste the full six-field FEN for the visible board:", parent=self.root)
        if fen:
            try:
                if len(fen.split()) != 6:
                    raise ValueError("Enter a full six-field FEN, including turn and castling rights.")
                self.tracker.set_fen(fen)
                self.side.set("Auto")
                self.invalidate()
                self.state_note.set(self.tracker.note)
                if self.live:
                    self.root.after(150, self.tick)
                elif self.last_image:
                    self.submit(self.last_image.copy(), live=False, detect=False)
            except ValueError as error:
                messagebox.showerror("Cannot load FEN", str(error))

    def close(self):
        if self.closed:
            return
        self.closed = True
        self.live = False
        self.generation += 1
        self.capture_box = None
        self.last_image = None
        # Cancel all scheduled capture/retry callbacks before destroying Tk.
        for callback in self.root.tk.splitlist(self.root.tk.call("after", "info")):
            self.root.after_cancel(callback)
        self.executor.shutdown(wait=False, cancel_futures=True)
        threading.Thread(target=close_engine, name="engine-cleanup", daemon=False).start()
        self.root.destroy()


def main():
    if sys.platform == "win32":
        try:
            ctypes.windll.shcore.SetProcessDpiAwareness(2)
        except Exception:
            pass
    logs = (Path(sys.executable).parent if getattr(sys, "frozen", False) else ROOT) / "logs"
    logs.mkdir(exist_ok=True)
    handler = RotatingFileHandler(logs / "app.log", maxBytes=200000, backupCount=2, encoding="utf-8")
    logging.basicConfig(level=logging.WARNING, handlers=[handler])
    root = tk.Tk()
    app = ChessVisionApp(root)
    if "--self-test" in sys.argv:
        import json
        report = Path(sys.executable).parent / "self-test.json"
        try:
            if not app.engine_path:
                raise RuntimeError("Packaged Stockfish missing")
            position = chess.Board()
            result = suggest(position, app.engine_path, seconds=.2)
            if result.move not in position.legal_moves:
                raise RuntimeError("Engine returned an illegal move")
            engine_checks = []
            for name, path in app.engines.items():
                if path:
                    check = suggest(position, path, seconds=.2)
                    if check.move not in position.legal_moves:
                        raise RuntimeError(f"Illegal move from {name}")
                    engine_checks.append({"name": name, "reported_name": check.engine, "move": check.move.uci()})
                    close_engine()
            report.write_text(json.dumps({"ok": True, "engine": result.engine, "move": result.move.uci(), "styles": len(app.reader.styles), "templates": len(app.reader.templates), "tk": tk.TkVersion, "engines": engine_checks}, indent=2), encoding="utf-8")
        except Exception as error:
            report.write_text(json.dumps({"ok": False, "error": str(error)}), encoding="utf-8")
        finally:
            app.close()
        return
    if "--demo" in sys.argv:
        root.after(400, app.demo)
    root.mainloop()


if __name__ == "__main__":
    main()

