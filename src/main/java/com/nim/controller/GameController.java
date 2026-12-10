package com.nim.controller;

import com.nim.file.FileManager;
import com.nim.service.GameService;
import com.nim.Entity.DongSoi;
import com.nim.Entity.Game;
import com.nim.Entity.LuotChoi;
import com.nim.view.component.Notification;
import com.nim.view.component.gameplayview.DongSoiPanel;
import com.nim.view.ui.GamePLayView;
import com.nim.view.ui.GameSettingView;
import com.nim.view.ui.GameView;
import com.nim.view.ui.SavedGameView;

import javax.swing.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GameController {
    private final GameView gameView;
    private final GameService gameService;
    private Game game;
    private final FileManager fileManager;
    private GamePLayView gamePLayView;

    // Luồng nền chuyên xử lý đọc/ghi file tuần tự, tránh xung đột dữ liệu
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private volatile boolean isBusy = false;

    public GameController(GameView gameView) {
        this.gameView = gameView;
        this.gameService = new GameService();
        this.fileManager = new FileManager();
        initController();
    }

    public void initController() {
        // Tiếp tục ván gần nhất
        gameView.getContinueButton().addActionListener(e -> loadRecentlyGameAsync());

        // Chơi với người
        gameView.getNewGameButton().addActionListener(e -> startNewGame(true));

        // Chơi với máy
        gameView.getAiGameButton().addActionListener(e -> startNewGame(false));

        // Ván chơi đã lưu
        gameView.getSavedGamesButton().addActionListener(e -> showALlGames());

        // Thiết lập ván chơi
        gameView.getSettingButon().addActionListener(e -> settingGame());

        //đóng ứng dụng
        gameView.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });
    }

    private void startNewGame(boolean gamemode) {
        ioExecutor.submit(() -> {
            try {
                Game newGame = gameService.createGame(gamemode,fileManager);
                SwingUtilities.invokeLater(() -> {
                    game = newGame;
                    gamePLayView = new GamePLayView(game);
                    gameView.addScreen(gamePLayView, "PLAY");
                    updateCurrentTurn();
                    gameView.showScreen("PLAY");
                    play();
                });
            } catch (IOException e) {
                SwingUtilities.invokeLater(() ->
                        showNotification(Notification.Type.ERROR, "Không thể tải ván chơi", false)
                );
            }
        });
    }

    // Hàm xử lí sự kiện bên GamePLayView
    public void play() {
        // Xóa sự kiện cũ để tránh đăng ký lặp khi mở lại màn hình
        for (java.awt.event.ActionListener al : gamePLayView.getPlayButton().getActionListeners()) {
            gamePLayView.getPlayButton().removeActionListener(al);
        }

        // Sự kiện thực hiện lượt chơi của người chơi
        gamePLayView.getPlayButton().addActionListener(e -> {
            if (!game.isGamemode() && game.getLuothientai() == 2) {
                return;
            }

            boolean moved = moveOfPlayer();
            if (!moved) return;

            gamePLayView.refreshPiles();
            updateCurrentTurn();

            if (!gameService.isContinue(game)) {
                saveGameAsync(game, false);
                printTheWinner(game);
                return;
            }

            // AI đi sau người chơi
            if (!game.isGamemode() && game.getLuothientai() == 2) {
                setEnableButton(false);

                Timer timer = new Timer(1000, ev -> {
                    ((Timer) ev.getSource()).stop();

                    if (!isBusy) moveOfAI();

                    if (game.getNgthang() == 0) {
                        gamePLayView.refreshPiles();
                    }
                });
                timer.setRepeats(false);
                timer.start();

                Timer unlockButton = new Timer(1300, ev -> {
                    ((Timer) ev.getSource()).stop();
                    setEnableButton(true);
                });
                unlockButton.setRepeats(false);
                unlockButton.start();
            }
        });

        // Sự kiện quay lại (lưu game trên luồng nền nếu chưa kết thúc)
        gamePLayView.getBackButton().addActionListener(e -> {
            if (game.getNgthang() == 0) {
                saveGameAsync(game, false);
            }
            gameView.showScreen("MAINPAGE");
        });

        // Sự kiện lượt trước đó
        gamePLayView.getPreviousButton().addActionListener(e -> {
            try {
                if (game.isGamemode()) {
                    LuotChoi previousLC = gameService.undoMove(game);
                    if (previousLC == null) {
                        showNotification(Notification.Type.WARNING, "Không còn lượt để quay lại!", false);
                        return;
                    }
                    restorePileUI(previousLC);
                    gameService.switchTurn(game);
                } else {
                    if (game.getLuotChoisStack().size() < 2) {
                        showNotification(Notification.Type.WARNING, "Không còn lượt để quay lại!", false);
                        return;
                    }
                    LuotChoi aiMove = gameService.undoMove(game);
                    LuotChoi playerMove = gameService.undoMove(game);

                    restorePileUI(aiMove);
                    gamePLayView.refreshPiles();
                    restorePileUI(playerMove);
                }

                gamePLayView.refreshPiles();
                updateCurrentTurn();
            } catch (java.util.EmptyStackException ex) {
                showNotification(Notification.Type.WARNING, "Không còn lượt để quay lại!", false);
            }
        });

        // Sự kiện lưu game thủ công
        gamePLayView.getSaveButton().addActionListener(e -> saveGameAsync(game, true));

        // Sự kiện gợi ý
        gamePLayView.getHintButton().addActionListener(e -> {
            String hint = gameService.hint(game.getDongSois());
            setEnableButton(false);
            showNotification(Notification.Type.INFO, hint, true);
            setEnableButton(true);
        });

        // AI đi trước
        if (!game.isGamemode() && game.getLuothientai() == 2) {
            setEnableButton(false);
            Timer timer = new Timer(800, ev -> {
                ((Timer) ev.getSource()).stop();
                moveOfAI();
            });
            timer.setRepeats(false);
            timer.start();

            Timer unlockButton = new Timer(1100, ev -> {
                ((Timer) ev.getSource()).stop();
                setEnableButton(true);
            });
            unlockButton.setRepeats(false);
            unlockButton.start();
        }
    }

    private boolean moveOfPlayer() {
        DongSoiPanel selectedPanel = gamePLayView.getSelectedPanel();
        if (selectedPanel == null) {
            showNotification(Notification.Type.WARNING, "Vui lòng chọn một đống sỏi bất kì", false);
            return false;
        }

        int quantity;
        try {
            quantity = Integer.parseInt(gamePLayView.getNumOfDS().getText());
        } catch (NumberFormatException e) {
            showNotification(Notification.Type.WARNING, "Vui lòng chọn một đống sỏi bất kì", false);
            return false;
        }

        DongSoi dongSoi = selectedPanel.getDongSoi();
        LuotChoi luotChoi = gameService.moveOfPLayer(game, dongSoi, quantity, game.getLuothientai());

        if (luotChoi == null) {
            showNotification(Notification.Type.ERROR, "Nước đi không hợp lệ", false);
            return false;
        }

        saveLuotChoi(luotChoi, gameService.getNextLuotChoiId());
        return true;
    }

    private void moveOfAI() {
        long startTime = System.nanoTime();
        LuotChoi luotChoiAI = gameService.moveOfAI(game);
        long endTime = System.nanoTime();

        long thoiGianNano = endTime - startTime;
        double thoiGianMili = thoiGianNano / 1_000_000.0;
        System.out.println("Thời gian AI tính toán: " + thoiGianNano + " ns (" + thoiGianMili + " ms)");

        if (luotChoiAI == null) return;

        gamePLayView.selectPanelByDongSoiId(luotChoiAI.getIddongsoi());
        gamePLayView.refreshPiles();
        saveLuotChoi(luotChoiAI, gameService.getNextLuotChoiId());
        updateCurrentTurn();

        int quantity = luotChoiAI.getBefore() - luotChoiAI.getAfter();
        showNotification(Notification.Type.INFO, "AI đã bốc " + quantity + " viên sỏi từ đống sỏi thứ " + luotChoiAI.getIddongsoi(), false);

        if (!gameService.isContinue(game)) {
            saveGameAsync(game, false);
            printTheWinner(game);
        }
    }

    private void restorePileUI(LuotChoi lc) {
        if (lc == null) return;
        gamePLayView.selectPanelByDongSoiId(lc.getIddongsoi());
        DongSoiPanel dsPanel = gamePLayView.getSelectedPanel();
        if (dsPanel != null) {
            dsPanel.getDongSoi().setSlhientai(lc.getBefore());
        }
    }

    private void printTheWinner(Game game) {
        if (game.isGamemode()) {
            int winner = (game.getLuothientai() == 2) ? 1 : 2;
            showNotification(Notification.Type.INFO, "Trò chơi kết thúc\nXin chúc mừng người chơi " + winner + " đã giành chiến thắng", true);
        } else {
            if (game.getLuothientai() == 1) {
                showNotification(Notification.Type.INFO, "Bạn đã thua\nHãy cố gắng hơn ở lần sau nhé", true);
            } else {
                showNotification(Notification.Type.INFO, "Thật tuyệt vời!!\nBạn đã chiến thắng AI\nXin chúc mừng", true);
            }
        }
        Timer timer = new Timer(1500, e -> {
            ((Timer) e.getSource()).stop();
            gameView.showScreen("MAINPAGE");
        });
        timer.setRepeats(false);
        timer.start();
    }

    // Đọc game gần nhất trên luồng nền
    private void loadRecentlyGameAsync() {
        ioExecutor.submit(() -> {
            try {
                int id = fileManager.recentlyFile();
                if (id < 0) {
                    SwingUtilities.invokeLater(() ->
                            showNotification(Notification.Type.ERROR, "Game không tồn tại", false)
                    );
                    return;
                }

                Game loadedGame = fileManager.loadGame(id);
                SwingUtilities.invokeLater(() -> {
                    this.game = loadedGame;
                    if (game.getNgthang() == 0) {
                        gamePLayView = new GamePLayView(game);
                        gameView.addScreen(gamePLayView, "PLAY");
                        updateCurrentTurn();
                        gameView.showScreen("PLAY");
                        play();
                    } else {
                        showNotification(Notification.Type.WARNING, "Trò chơi đã kết thúc", false);
                    }
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() ->
                        showNotification(Notification.Type.ERROR, "Không tìm thấy Game", false)
                );
            }
        });
    }

    // Lưu game trên luồng nền
    private void saveGameAsync(Game gameToSave, boolean showSuccessToast) {
        ioExecutor.submit(() -> {
            try {
                fileManager.saveGame(gameToSave);
                if (showSuccessToast) {
                    SwingUtilities.invokeLater(() ->
                            showNotification(Notification.Type.SUCCESS, "Lưu ván chơi thành công", false)
                    );
                }
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() ->
                        showNotification(Notification.Type.ERROR, "Không thể lưu ván chơi", false)
                );
            }
        });
    }

    private void showNotification(Notification.Type type, String message, boolean check) {
        Notification notification = new Notification(gameView, type, message, check);
        notification.showNotification(check);
    }

    // Lưu lượt chơi trên luồng nền
    public void saveLuotChoi(LuotChoi luotChoi, int idLuotChoi) {
        gameService.generateNextLuotChoiId();
        game.themLuotChoi(luotChoi);
        isBusy = true;
        gamePLayView.getPlayButton().setEnabled(false);

        ioExecutor.submit(() -> {
            try {
                fileManager.saveLuotChoi(luotChoi, idLuotChoi);
                SwingUtilities.invokeLater(() -> {
                    isBusy = false;
                    gamePLayView.getPlayButton().setEnabled(true);
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    isBusy = false;
                    gamePLayView.getPlayButton().setEnabled(true);
                    showNotification(Notification.Type.ERROR, "Có lỗi khi lưu lượt chơi", false);
                });
            }
        });
    }

    private void updateCurrentTurn() {
        int currentPlayer = game.getLuothientai();
        if (game.isGamemode()) {
            gamePLayView.updateCurrentTurn("Lượt hiện tại: Người chơi " + currentPlayer);
        } else {
            gamePLayView.updateCurrentTurn(currentPlayer == 1 ? "Lượt hiện tại: Bạn" : "Lượt hiện tại: AI");
        }
    }

    public void setEnableButton(boolean isEnable) {
        gamePLayView.getPlayButton().setEnabled(isEnable);
        gamePLayView.getBackButton().setEnabled(isEnable);
        gamePLayView.getPreviousButton().setEnabled(isEnable);
        gamePLayView.getSaveButton().setEnabled(isEnable);
        gamePLayView.getHintButton().setEnabled(isEnable);
    }

    // Tải danh sách và xóa ván chơi trên luồng nền
    public void showALlGames() {
        ioExecutor.submit(() -> {
            List<Game> games = fileManager.loadAllGames();
            SwingUtilities.invokeLater(() -> {
                SavedGameView savedGameView = new SavedGameView(games,
                        selectedGame -> ioExecutor.submit(() -> {
                            boolean exists = fileManager.isExistedGame(selectedGame);
                            SwingUtilities.invokeLater(() -> {
                                if (!exists) {
                                    showNotification(Notification.Type.WARNING, "Game không tồn tại!", false);
                                    showALlGames(); // Tải lại danh sách cho đồng bộ
                                    return;
                                }
                                game = selectedGame;
                                gamePLayView = new GamePLayView(game);
                                gameView.addScreen(gamePLayView, "PLAY");
                                updateCurrentTurn();
                                gameView.showScreen("PLAY");
                                play();
                            });
                        }),
                        deleteGame -> ioExecutor.submit(() -> {
                            fileManager.deleteGame(deleteGame);
                            SwingUtilities.invokeLater(() -> {
                                showNotification(Notification.Type.SUCCESS, "Đã xóa game " + deleteGame.getGame_id(), false);
                                showALlGames();
                            });
                        })
                );

                gameView.addScreen(savedGameView, "SAVED");
                gameView.showScreen("SAVED");
                savedGameView.getBackButton().addActionListener(e -> gameView.showScreen("MAINPAGE"));
            });
        });
    }

    public void settingGame() {
        GameSettingView gameSettingView = new GameSettingView();
        gameView.addScreen(gameSettingView, "SETTING");
        gameView.showScreen("SETTING");

        gameSettingView.getStartButton().addActionListener(e -> {
            boolean gamemode = gameSettingView.isGameMode();
            int firstPlayer = gameSettingView.getFirstPlayer();
            boolean isRandom = gameSettingView.isRandomPileCount();

            if (!isRandom && !gameSettingView.isValidInput()) {
                showNotification(Notification.Type.ERROR, "Số lượng sỏi phải nằm trong khoảng 1 - 50", true);
                return;
            }

            int numOfDS = isRandom ? 0 : gameSettingView.getPileCount();

            ioExecutor.submit(() -> {
                try {
                    Game newGame = isRandom
                            ? gameService.createGame(gamemode, firstPlayer)
                            : gameService.createGame(gamemode, numOfDS, firstPlayer);

                    SwingUtilities.invokeLater(() -> {
                        if (newGame == null) {
                            showNotification(Notification.Type.ERROR, "Không thể khởi tạo ván chơi", false);
                            return;
                        }
                        game = newGame;
                        gamePLayView = new GamePLayView(game);
                        gameView.addScreen(gamePLayView, "PLAY");
                        gameView.showScreen("PLAY");
                        play();
                        updateCurrentTurn();
                    });
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() ->
                            showNotification(Notification.Type.ERROR, "Không thể tạo ván chơi", false)
                    );
                }
            });
        });

        gameSettingView.getBackButton().addActionListener(e -> gameView.showScreen("MAINPAGE"));
    }

    // Gọi hàm này khi đóng ứng dụng để giải phóng luồng nền
    public void shutdown() {
        ioExecutor.shutdown();
    }
}