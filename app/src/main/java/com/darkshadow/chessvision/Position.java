package com.darkshadow.chessvision;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class Position {
    static final String START = "rnbqkbnrpppppppp................................PPPPPPPPRNBQKBNR";
    static final String TYPES = " pnbrqk";
    static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};
    static final int MATE = 30000;
    static final int[][] KNIGHTS = {{1,2},{2,1},{2,-1},{1,-2},{-1,-2},{-2,-1},{-2,1},{-1,2}};
    static final int[][] RAYS = {{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
    final char[] cells;
    final boolean white;
    final int rights;
    final int ep;

    Position(char[] cells, boolean white, int rights, int ep) {
        this.cells = cells; this.white = white; this.rights = rights; this.ep = ep;
    }

    static int type(char p) { return TYPES.indexOf(Character.toLowerCase(p)); }
    static boolean color(char p) { return Character.isUpperCase(p); }
    static boolean inside(int x, int y) { return x >= 0 && x < 8 && y >= 0 && y < 8; }
    static String square(int i) { return "" + (char)('a' + i%8) + (8-i/8); }

    static final class Move {
        final int from, to;
        final char promotion;
        Move(int from, int to) { this(from, to, '.'); }
        Move(int from, int to, char promotion) { this.from = from; this.to = to; this.promotion = promotion; }
        String label() { return square(from) + " → " + square(to) + (promotion == '.' ? "" : "  =" + Character.toUpperCase(promotion)); }
    }

    int king(boolean side) {
        for (int i = 0; i < 64; i++) if (cells[i] == (side ? 'K' : 'k')) return i;
        return -1;
    }

    boolean attacked(int square, boolean byWhite) {
        if (square < 0) return true;
        int x = square%8, y = square/8;
        for (int dx : new int[]{-1,1}) {
            int py = y + (byWhite ? 1 : -1);
            if (inside(x+dx, py) && cells[py*8+x+dx] == (byWhite ? 'P' : 'p')) return true;
        }
        for (int[] d : KNIGHTS) {
            int nx = x+d[0], ny = y+d[1];
            if (inside(nx, ny) && cells[ny*8+nx] == (byWhite ? 'N' : 'n')) return true;
        }
        for (int ray = 0; ray < RAYS.length; ray++) {
            int[] d = RAYS[ray];
            for (int n = 1; n < 8; n++) {
                int nx = x+d[0]*n, ny = y+d[1]*n;
                if (!inside(nx, ny)) break;
                char p = cells[ny*8+nx];
                if (p == '.') continue;
                int kind = type(p);
                if (color(p) == byWhite && (kind == 5 || kind == (ray < 4 ? 4 : 3) || (kind == 6 && n == 1))) return true;
                break;
            }
        }
        return false;
    }

    boolean valid() {
        int[] kings = new int[2], pawns = new int[2], pieces = new int[2];
        for (int i = 0; i < 64; i++) {
            if (cells[i] == '.') continue;
            int side = color(cells[i]) ? 0 : 1;
            pieces[side]++;
            if (type(cells[i]) == 6) kings[side]++;
            if (type(cells[i]) == 1) {
                if (i < 8 || i >= 56) return false;
                pawns[side]++;
            }
        }
        return kings[0] == 1 && kings[1] == 1 && pawns[0] <= 8 && pawns[1] <= 8
            && pieces[0] <= 16 && pieces[1] <= 16 && !attacked(king(!white), white);
    }

    private List<Move> pseudoLegal() {
        List<Move> moves = new ArrayList<>();
        for (int from = 0; from < 64; from++) {
            char p = cells[from];
            if (p == '.' || color(p) != white) continue;
            int kind = type(p), x = from%8, y = from/8;
            if (kind == 1) {
                int step = white ? -8 : 8, next = from+step;
                if (next < 0 || next >= 64) continue;
                if (cells[next] == '.') {
                    addPawn(moves, from, next);
                    if (y == (white ? 6 : 1) && cells[next+step] == '.') moves.add(new Move(from, next+step));
                }
                for (int dx : new int[]{-1,1}) {
                    if (x+dx < 0 || x+dx >= 8) continue;
                    char target = cells[next+dx];
                    if ((target != '.' && color(target) != white && type(target) != 6) || next+dx == ep)
                        addPawn(moves, from, next+dx);
                }
                continue;
            }
            int[][] directions = kind == 2 ? KNIGHTS : RAYS;
            int begin = kind == 3 ? 4 : 0, end = kind == 4 ? 4 : 8;
            for (int i = begin; i < end; i++) {
                int[] d = directions[i];
                for (int n = 1; n <= (kind == 2 || kind == 6 ? 1 : 7); n++) {
                    int nx = x+n*d[0], ny = y+n*d[1];
                    if (!inside(nx, ny)) break;
                    int to = ny*8+nx;
                    char target = cells[to];
                    if (target == '.' || (color(target) != white && type(target) != 6)) moves.add(new Move(from, to));
                    if (target != '.') break;
                }
            }
            if (kind == 6 && from == (white ? 60 : 4) && !attacked(from, !white)) {
                int mask = rights >> (white ? 0 : 2);
                char rook = white ? 'R' : 'r';
                if ((mask&1) != 0 && cells[from+3] == rook && cells[from+1] == '.' && cells[from+2] == '.'
                    && !attacked(from+1, !white)) moves.add(new Move(from, from+2));
                if ((mask&2) != 0 && cells[from-4] == rook && cells[from-1] == '.' && cells[from-2] == '.'
                    && cells[from-3] == '.' && !attacked(from-1, !white)) moves.add(new Move(from, from-2));
            }
        }
        return moves;
    }

    List<Move> legal() {
        List<Move> moves=pseudoLegal();
        for (java.util.Iterator<Move> it = moves.iterator(); it.hasNext();) {
            Position next = play(it.next());
            if (next.attacked(next.king(white),!white)) it.remove();
        }
        return moves;
    }

    private void addPawn(List<Move> moves, int from, int to) {
        if (to >= 8 && to < 56) { moves.add(new Move(from, to)); return; }
        for (char promotion : (white ? "QRBN" : "qrbn").toCharArray()) moves.add(new Move(from, to, promotion));
    }

    Position play(Move move) {
        char[] next = cells.clone();
        int from = move.from, to = move.to, kind = type(next[from]);
        int newRights = rights, newEp = -1;
        next[to] = move.promotion == '.' ? next[from] : move.promotion;
        next[from] = '.';
        if (kind == 1) {
            if (to == ep && cells[to] == '.') next[to+(white ? 8 : -8)] = '.';
            if (Math.abs(to-from) == 16) newEp = (to+from)/2;
        }
        if (kind == 6) {
            newRights &= white ? 12 : 3;
            if (to-from == 2) { next[from+1] = next[from+3]; next[from+3] = '.'; }
            if (to-from == -2) { next[from-1] = next[from-4]; next[from-4] = '.'; }
        }
        int[] corners = {63,56,7,0};
        for (int i = 0; i < 4; i++) if (from == corners[i] || to == corners[i]) newRights &= ~(1<<i);
        return new Position(next, !white, newRights, newEp);
    }

    Position follow(char[] observed) {
        if (Arrays.equals(cells, observed)) return this;
        List<Position> matches = new ArrayList<>();
        List<Move> candidates=legal();
        for (Move move : candidates) {
            Position next = play(move);
            if (Arrays.equals(next.cells, observed)) matches.add(next);
        }
        if (matches.size() == 1) return matches.get(0);
        if (!matches.isEmpty()) return null;
        for (Move first : candidates) {
            Position next = play(first);
            for (Move second : next.legal()) {
                Position end = next.play(second);
                if (Arrays.equals(end.cells, observed)) matches.add(end);
            }
            if (matches.size() > 1) return null;
        }
        return matches.size() == 1 ? matches.get(0) : null;
    }

    Move best() {
        List<Move> moves = legal();
        if (moves.isEmpty()) return null;
        order(moves);
        Move best = moves.get(0);
        Search search = new Search();
        for (int depth = 1; depth <= 5; depth++) {
            Move candidateBest = best;
            int score = -32000;
            try {
                for (Move move : moves) {
                    int candidate = -play(move).search(search,depth-1,1,-32000,-score);
                    if (candidate > score) { score = candidate; candidateBest = move; }
                }
            } catch (SearchExpired ignored) {
                break;
            }
            best = candidateBest;
            moves.remove(best);
            moves.add(0,best);
            if (score >= MATE-depth) break;
        }
        return best;
    }

    private static final class SearchExpired extends RuntimeException {
        SearchExpired() { super(null,null,false,false); }
    }

    private static final class Search {
        final long deadline = System.nanoTime() + 250_000_000L;
        int nodes;
        void checkTime() {
            if ((++nodes & 63) == 0 && System.nanoTime() >= deadline) throw new SearchExpired();
        }
    }

    private int search(Search limits, int depth, int ply, int alpha, int beta) {
        limits.checkTime();
        boolean checked = attacked(king(white),!white);
        // Validate moves lazily. Quiet leaf moves only need checking until
        // one legal move rules out stalemate. Reuse each child for recursion.
        List<Move> moves = pseudoLegal();
        boolean leaf = depth <= 0 && !checked;
        boolean found = false;
        int stand = depth <= 0 ? evaluate() : 0;
        order(moves);
        for (Move move : moves) {
            boolean quiet = cells[move.to] == '.' && move.to != ep && move.promotion == '.';
            if (leaf && found && quiet) continue;
            Position child = play(move);
            if (child.attacked(child.king(white), !white)) continue;
            if (!found) {
                found = true;
                if (depth <= -4) return stand;
                if (leaf) {
                    if (stand >= beta) return stand;
                    alpha = Math.max(alpha, stand);
                }
            }
            if (leaf && quiet) continue;
            int score = -child.search(limits,depth-1,ply+1,-beta,-alpha);
            if (score >= beta) return score;
            alpha = Math.max(alpha, score);
        }
        if (!found) return checked ? -MATE+ply : 0;
        return alpha;
    }
    private int evaluate() {
        int score = 0;
        for (int i = 0; i < 64; i++) {
            char piece = cells[i];
            if (piece == '.') continue;
            int kind = type(piece), row = i/8, file = i%8;
            boolean side = color(piece);
            int center = 14-Math.abs(2*file-7)-Math.abs(2*row-7);
            int bonus = kind == 6 ? 0 : center*2;
            if (kind == 1) {
                int advance = side ? 6-row : row-1;
                int centralFile = 7-Math.abs(2*file-7);
                bonus += advance*(6+2*centralFile);
            }
            score += (side == white ? 1 : -1)*(VALUE[kind]+bonus);
        }
        return score;
    }

    private void order(List<Move> moves) {
        java.util.Collections.sort(moves,(a,b) -> Integer.compare(capturePriority(b),capturePriority(a)));
    }

    private int capturePriority(Move move) {
        char target = cells[move.to];
        int victim = target == '.' ? (move.to == ep && type(cells[move.from]) == 1 ? 100 : 0) : VALUE[type(target)];
        return (victim == 0 ? 0 : 10*victim-VALUE[type(cells[move.from])])
                + (move.promotion == '.' ? 0 : VALUE[type(move.promotion)]);
    }
}

