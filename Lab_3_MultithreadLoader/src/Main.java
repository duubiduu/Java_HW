import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;

public class Main extends JFrame {
    private static final long serialVersionUID = 1L;
    private final JButton open = new JButton("Открыть список…");
    private final JButton demo = new JButton("Демо");
    private final JButton choose = new JButton("Выбрать папку…");
    private final JTextField pathField = new JTextField();
    private Path destination = Paths.get("downloads").toAbsolutePath().normalize();
    private Path demoList;
    private final JButton start = new JButton("Скачать");
    private final JButton cancel = new JButton("Отменить выбранную");
    private final JButton folder = new JButton("Открыть папку");
    private final JSpinner limit = new JSpinner(new SpinnerNumberModel(2, 1, 10, 1));
    private final JLabel info = new JLabel("Выберите .txt со ссылками, по одной в строке");
    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"Файл", "URL", "Прогресс", "Попытка", "Состояние"}, 0);
    private final JTable table = new JTable(model);
    private final Timer timer = new Timer(150, e -> updateTable());
    private List<String> urls;
    private DownloadManager manager;
    private boolean closing;

    public Main() {
        super("Загрузчик файлов");
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        top.add(open);
        top.add(demo);
        top.add(new JLabel("Потоков"));
        top.add(limit);
        top.add(start);
        top.add(cancel);
        JPanel location = new JPanel(new BorderLayout(8, 0));
        location.setBorder(BorderFactory.createEmptyBorder(0, 8, 8, 8));
        location.add(choose, BorderLayout.WEST);
        pathField.setEditable(false);
        showPath(destination);
        location.add(pathField, BorderLayout.CENTER);
        location.add(folder, BorderLayout.EAST);
        JPanel header = new JPanel(new BorderLayout());
        header.add(top, BorderLayout.NORTH);
        header.add(location, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);

        table.setDefaultEditor(Object.class, null);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(30);
        table.setFillsViewportHeight(true);
        table.setGridColor(new Color(220, 226, 232));
        table.setIntercellSpacing(new Dimension(6, 4));
        table.getTableHeader().setReorderingAllowed(false);
        int[] widths = {155, 250, 150, 70, 195};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        UIManager.put("ProgressBar.selectionForeground", Color.WHITE);
        UIManager.put("ProgressBar.selectionBackground", new Color(26, 49, 72));
        JProgressBar bar = new JProgressBar(0, 100);
        bar.setBorderPainted(false);
        bar.setBackground(new Color(237, 241, 245));
        bar.setStringPainted(true);
        table.getColumnModel().getColumn(2).setCellRenderer((t, value, selected, focused, row, col) -> {
            int percent = value instanceof Integer ? (int) value : 0;
            bar.setValue(percent);
            bar.setForeground(percent == 100 ? new Color(18, 123, 86) : new Color(32, 99, 174));
            bar.setString(value instanceof Integer ? percent + "%" : value.toString());
            return bar;
        });
        add(new JScrollPane(table), BorderLayout.CENTER);
        info.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        add(info, BorderLayout.SOUTH);

        start.setEnabled(false);
        cancel.setEnabled(false);
        folder.setEnabled(false);
        open.addActionListener(e -> chooseList());
        choose.addActionListener(e -> chooseFolder());
        demo.addActionListener(e -> {
            try {
                if (demoList == null) demoList = Demo.createList();
                loadList(demoList);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Не удалось запустить демо " + ex.getMessage());
            }
        });
        start.addActionListener(e -> startBatch());
        cancel.addActionListener(e -> {
            manager.tasks.get(table.getSelectedRow()).cancel();
            updateTable();
        });
        table.getSelectionModel().addListSelectionListener(e -> updateCancelButton());
        folder.addActionListener(e -> {
            try {
                Desktop.getDesktop().open(manager.getFolder().toFile());
            } catch (IOException | UnsupportedOperationException ex) {
                JOptionPane.showMessageDialog(this, manager.getFolder().toAbsolutePath());
            }
        });

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            public void windowClosing(WindowEvent e) {
                if (!timer.isRunning()) System.exit(0);
                if (JOptionPane.showConfirmDialog(Main.this, "Отменить загрузки и выйти?",
                        "Выход", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                    closing = true;
                    for (DownloadTask task : manager.tasks) task.cancel();
                    if (!timer.isRunning()) System.exit(0);
                }
            }
        });
        setMinimumSize(new Dimension(760, 300));
        setSize(950, 570);
        setLocationRelativeTo(null);
    }

    private void chooseList() {
        JFileChooser chooser = new JFileChooser(".");
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            loadList(chooser.getSelectedFile().toPath());
        }
    }

    private void showPath(Path path) {
        pathField.setText(path.toString());
        pathField.setToolTipText(path.toString());
        pathField.setCaretPosition(pathField.getText().length());
    }

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser(destination.toFile());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Где создать папку с результатами?");
        if (chooser.showDialog(this, "Выбрать") == JFileChooser.APPROVE_OPTION) {
            destination = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
            showPath(destination);
            folder.setEnabled(false);
            info.setText("При скачивании здесь появится подпапка с датой и временем");
        }
    }

    void loadList(Path path) {
        try {
            List<String> list = FileUtils.readUrls(path);
            if (list.isEmpty()) throw new IOException("Список пуст");
            urls = list;
            model.setRowCount(0);
            for (String url : urls) {
                String name = FileUtils.getName(url, model.getRowCount() + 1);
                model.addRow(new Object[]{name, url, 0, "-", "В очереди"});
            }
            showPath(destination);
            info.setText((path.equals(demoList) ? "Демо" : path.getFileName()) + "     Ссылок: " + urls.size());
            start.setEnabled(true);
            folder.setEnabled(false);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Не удалось прочитать список " + e.getMessage());
        }
    }

    private void startBatch() {
        try {
            limit.commitEdit();
            manager = new DownloadManager(urls, destination);
            table.clearSelection();
            table.scrollRectToVisible(table.getCellRect(0, 0, true));
            manager.start((int) limit.getValue());
            showPath(manager.getFolder());
            open.setEnabled(false);
            demo.setEnabled(false);
            choose.setEnabled(false);
            limit.setEnabled(false);
            start.setEnabled(false);
            folder.setEnabled(true);
            timer.start();
            updateTable();
        } catch (IOException | java.text.ParseException e) {
            JOptionPane.showMessageDialog(this, "Не удалось начать загрузку " + e.getMessage());
        }
    }

    private void updateCancelButton() {
        int row = table.getSelectedRow();
        cancel.setEnabled(timer.isRunning() && row >= 0 && manager.tasks.get(row).canCancel());
    }

    private Object progress(DownloadTask task) {
        if (task.status.equals("Готово")) return 100;
        long size = task.size;
        if (size > 0) return (int) Math.min(99, task.downloaded * 100 / size);
        if (task.downloaded > 0) return task.downloaded + " Б";
        return 0;
    }

    private void updateTable() {
        boolean done = manager.isFinished();
        int finished = 0, queued = 0, active = 0, retrying = 0;
        for (int i = 0; i < manager.tasks.size(); i++) {
            DownloadTask task = manager.tasks.get(i);
            String status = task.status;
            model.setValueAt(progress(task), i, 2);
            model.setValueAt(task.attempt + " / " + DownloadTask.MAX_ATTEMPTS, i, 3);
            model.setValueAt(status, i, 4);
            if (status.equals("В очереди")) queued++;
            else if (status.equals("Загрузка")) active++;
            else if (status.startsWith("Повтор")) retrying++;
            else finished++;
        }
        updateCancelButton();
        info.setText("Загружается: " + active + "     В очереди: " + queued
                + "     Ждут повтора: " + retrying + "     Завершено: " + finished + " из " + urls.size());
        if (!done) return;

        timer.stop();
        try {
            String summary = FileUtils.writeReport(manager);
            info.setText(summary + "      Отчёт сохранён в report.txt");
        } catch (IOException e) {
            info.setText("Не удалось сохранить отчёт " + e.getMessage());
        }
        open.setEnabled(true);
        demo.setEnabled(true);
        choose.setEnabled(true);
        limit.setEnabled(true);
        start.setEnabled(true);
        if (closing) System.exit(0);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            Main window = new Main();
            window.setVisible(true);
            if (args.length > 0) window.loadList(Paths.get(args[0]));
        });
    }
}
