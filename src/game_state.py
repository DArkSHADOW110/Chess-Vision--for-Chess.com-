"""Track state from observed legal moves without inventing hidden castling/EP rights."""
import chess
import chess.pgn
import io


def placement_key(board):
    return (board.occupied_co[0], board.occupied_co[1], board.pawns,
            board.knights, board.bishops, board.rooks, board.queens, board.kings)


def opening_state(observed, max_plies=2):
    """Recover exact early state, including turn and rights, from unique legal play."""
    if max_plies <= 2 and chess.popcount(observed.occupied) != 32:
        return None
    target = placement_key(observed)
    matches = {}
    def visit(board, depth):
        if placement_key(board) == target:
            matches[board.fen(en_passant="fen")] = board.copy(stack=True)
            return
        if depth:
            for move in list(board.legal_moves):
                board.push(move)
                visit(board, depth-1)
                board.pop()
    visit(chess.Board(), max_plies)
    return next(iter(matches.values())) if len(matches) == 1 else None


def parse_game_state(text):
    text = text.strip()
    if len(text.split()) == 6 and "/" in text.split()[0]:
        board = chess.Board(text)
    else:
        game = chess.pgn.read_game(io.StringIO(text))
        if game is None or game.errors or (not any(game.mainline_moves()) and "FEN" not in game.headers):
            raise ValueError("Cannot read this PGN. Paste the full current game PGN or six-field FEN.")
        board = game.end().board()
    if not board.is_valid():
        raise ValueError("The supplied game state is invalid.")
    return board


def visible_states(candidates):
    """Return legal orientation/turn choices with unknown special rights cleared."""
    choices = {}
    for orientation, result in candidates:
        if result.uncertain:
            continue
        for turn in (chess.WHITE, chess.BLACK):
            board = result.board.copy(stack=False)
            board.turn = turn
            board.castling_rights = chess.BB_EMPTY
            board.ep_square = None
            if board.is_valid():
                choices[orientation, turn] = board
    return choices


class StateTracker:
    def __init__(self):
        self.board = None
        self.note = "Start sharing from the initial position for full game-state tracking."

    def reset(self):
        self.__init__()

    def set_fen(self, fen):
        board = chess.Board(fen)
        if not board.is_valid():
            raise ValueError("FEN is not a valid standard chess position")
        self.board = board
        self.note = "Full state loaded from FEN."

    def update(self, observed, side="Auto"):
        placement = observed.board_fen()
        if self.board is not None and self.board.board_fen() == placement:
            if side != "Auto" and self.board.turn != (side == "White"):
                raise ValueError("Selected side disagrees with tracked turn. Choose Auto or reset state.")
            return self.board.copy(stack=True)
        if placement == chess.Board().board_fen():
            if side == "Black":
                raise ValueError("The standard starting position has White to move.")
            self.board = chess.Board()
            self.note = "Synced from starting position; turn, castling and en passant are tracked."
            return self.board.copy(stack=True)
        if self.board is not None:
            target = placement_key(observed)
            matches = []
            for first in list(self.board.legal_moves):
                candidate = self.board.copy(stack=True)
                candidate.push(first)
                if placement_key(candidate) == target:
                    matches.append(candidate)
                # A reply always changes the replying side's occupied squares.
                if candidate.occupied_co[candidate.turn] == observed.occupied_co[candidate.turn]:
                    continue
                for second in list(candidate.legal_moves):
                    candidate.push(second)
                    if placement_key(candidate) == target:
                        matches.append(candidate.copy(stack=True))
                    candidate.pop()
            if len(matches) == 1:
                candidate = matches[0]
                if side != "Auto" and candidate.turn != (side == "White"):
                    raise ValueError("Selected side disagrees with tracked turn. Choose Auto.")
                self.board = candidate
                self.note = "Legal moves tracked from the previous frame."
                return self.board.copy(stack=True)
            raise ValueError("Position changed beyond tracking or recognition is wrong. Reset state or load the exact FEN.")
        if side == "Auto":
            raise ValueError("Turn is unknown. Start from the initial position, select Side to move, or load FEN.")
        candidate = observed.copy()
        candidate.turn = side == "White"
        candidate.castling_rights = chess.BB_EMPTY
        candidate.ep_square = None
        if not candidate.is_valid():
            raise ValueError("Recognized position is invalid for the selected side. Check the preview and orientation.")
        self.board = candidate
        self.note = "Manual turn. Unknown castling/en passant rights are disabled; load FEN for exact state."
        return self.board.copy(stack=True)

