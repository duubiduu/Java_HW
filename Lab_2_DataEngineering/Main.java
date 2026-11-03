import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

public class Main extends JFrame {
    private static final String[] COLUMNS = {
            "№ Паспорта док.", "Дата ремонта", "Стоимость", "ID Клиента (Права)", "Госномер авто", "ID Механика"};
    private static final String BACKUP_PREFIX = "backup_state";
    private static final double MAX_COST = 100_000;

    private final DataEngine db = new DataEngine("autoservice_db");
    private final DefaultTableModel model = new DefaultTableModel(COLUMNS, 0) {
        @Override
        public boolean isCellEditable(int row, int column) { return false; }
    };

    public Main() {
        super("Лабораторная работа №2 - Управление Заказ-Нарядами");
        setSize(950, 600);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        add(new JScrollPane(new JTable(model)), BorderLayout.CENTER);
        add(createSidePanel(), BorderLayout.WEST);
        add(createTopPanel(), BorderLayout.NORTH);
        refreshTable();
    }

    private JPanel createSidePanel() {
        JPanel panel = new JPanel(new GridLayout(6, 1, 5, 5));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        panel.add(button("Добавить запись", () -> showOrderDialog(null)));
        panel.add(button("Найти по ID", this::findById));
        panel.add(button("Найти по Госномеру", this::findByPlate));
        panel.add(button("Редактировать по ID", this::editById));
        panel.add(button("Удалить по ID", this::deleteById));
        return panel;
    }

    private JPanel createTopPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        panel.add(button("Показать все записи", this::refreshTable));
        panel.add(button("Очистить БД", this::clearDatabase));
        panel.add(button("Создать бэкап", this::backup));
        panel.add(button("Восстановить бэкап", this::restore));
        panel.add(button("Экспорт в Excel (*.csv)", this::exportCsv));
        return panel;
    }

    private static JButton button(String text, Runnable action) {
        JButton button = new JButton(text);
        button.addActionListener(e -> action.run());
        return button;
    }

    private void findById() {
        Long id = askId("Введите 10 цифр паспорта документа (XXXX-XXXXXX или без тире):");
        if (id != null) showSingle(db.findById(id), "Запись с указанным паспортом не найдена.");
    }

    private void findByPlate() {
        String plate = JOptionPane.showInputDialog(this, "Введите госномер (например, В273АП45):");
        if (plate == null) return;
        if (plate.isBlank()) {
            info("Госномер не может быть пустым!");
            return;
        }
        showSingle(db.findByCarPlate(plate), "Заказ-наряд с таким госномером не найден.");
    }

    private void editById() {
        Long id = askId("Введите 10 цифр паспорта редактируемого документа:");
        if (id == null) return;
        Order order = db.findById(id);
        if (order == null) info("Запись для редактирования не найдена.");
        else showOrderDialog(order);
    }

    private void deleteById() {
        Long id = askId("Введите 10 цифр паспорта документа для удаления:");
        if (id == null) return;
        if (db.deleteRecord(id)) refreshTable();
        else info("Удаление невозможно. Запись не найдена.");
    }

    private void clearDatabase() {
        int answer = JOptionPane.showConfirmDialog(this, "Вы уверены, что хотите полностью стереть файлы БД?");
        if (answer == JOptionPane.YES_OPTION) {
            db.clearDatabase();
            refreshTable();
        }
    }

    private void backup() {
        info(db.createBackup(BACKUP_PREFIX) ? "Бэкап успешно создан!" : "Не удалось создать бэкап.");
    }

    private void restore() {
        if (db.restoreFromBackup(BACKUP_PREFIX)) {
            refreshTable();
            info("Состояние базы данных успешно восстановлено!");
        } else {
            info("Файл резервной копии не найден!");
        }
    }

    private void exportCsv() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("exported_orders.csv"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            info(db.exportToCsv(chooser.getSelectedFile())
                    ? "Данные успешно экспортированы!" : "Не удалось сохранить файл.");
        }
    }

    private void showOrderDialog(Order existing) {
        boolean edit = existing != null;
        String[] labels = {
                "№ Паспорта (10 цифр):", "Дата (ГГГГ-ММ-ДД):", "Стоимость (макс 100 000):",
                "ID Клиента (Права, 16 цифр):", "Госномер (А123ВС45):", "ID Механика (1-32):"};

        JTextField[] fields = new JTextField[labels.length];
        JPanel form = new JPanel(new GridLayout(labels.length, 2, 5, 5));
        form.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        for (int i = 0; i < labels.length; i++) {
            fields[i] = new JTextField();
            form.add(new JLabel(labels[i]));
            form.add(fields[i]);
        }
        if (edit) {
            Object[] row = toRow(existing);
            for (int i = 0; i < fields.length; i++) fields[i].setText(String.valueOf(row[i]));
            fields[0].setEditable(false);
        }

        JDialog dialog = new JDialog(this, edit ? "Редактирование записи" : "Добавление новой записи", true);
        JButton save = new JButton("Сохранить");
        JButton cancel = new JButton("Отмена");
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(save);
        buttons.add(cancel);
        dialog.add(form, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);

        cancel.addActionListener(e -> dialog.dispose());
        save.addActionListener(e -> {
            Order order;
            try {
                order = parseOrder(fields, edit);
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(dialog, ex.getMessage());
                return;
            }
            if (edit ? db.updateRecord(order) : db.addRecord(order)) {
                refreshTable();
                dialog.dispose();
            } else {
                JOptionPane.showMessageDialog(dialog,
                        "Не удалось сохранить: возможно, такой номер документа или госномер уже заняты.");
            }
        });

        dialog.setSize(420, 320);
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private static Order parseOrder(JTextField[] f, boolean edit) {
        String idText = f[0].getText().trim();
        if (!edit && !idText.matches("\\d{4}-?\\d{6}")) {
            throw new IllegalArgumentException("№ Паспорта должен быть 10 цифр (1234-567890 или 1234567890).");
        }
        long id = Long.parseLong(idText.replace("-", ""));

        String date = f[1].getText().trim();
        try {
            LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Введите существующую дату в формате ГГГГ-ММ-ДД (2023-10-12).");
        }

        double cost;
        try {
            cost = Double.parseDouble(f[2].getText().trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Стоимость обязана быть числом!");
        }
        if (!(cost >= 0 && cost <= MAX_COST)) {
            throw new IllegalArgumentException("Стоимость ремонтных работ: от 0 до 100 000 руб.");
        }

        String clientId = f[3].getText().trim();
        if (!clientId.matches("\\d{16}")) {
            throw new IllegalArgumentException("Ошибка прав Клиента! Ожидается строго 16 цифр.");
        }

        String plate = f[4].getText().trim().toUpperCase();
        if (!plate.matches("[А-ЯA-Z]\\d{3}[А-ЯA-Z]{2}\\d{2,3}")) {
            throw new IllegalArgumentException(
                    "Ошибка госномера! Шаблон: буква, 3 цифры, 2 буквы, 2-3 цифры региона (В273АП45).");
        }

        int mechanic;
        try {
            mechanic = Integer.parseInt(f[5].getText().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("ID механика должен быть целым числом!");
        }
        if (mechanic < 1 || mechanic > 32) {
            throw new IllegalArgumentException("ID механика: допустимы значения от 1 до 32.");
        }

        return new Order(id, date, cost, clientId, plate, mechanic);
    }


    private void refreshTable() {
        model.setRowCount(0);
        db.getAllActiveRecords().forEach(o -> model.addRow(toRow(o)));
    }

    private void showSingle(Order order, String notFoundMessage) {
        if (order == null) {
            info(notFoundMessage);
            return;
        }
        model.setRowCount(0);
        model.addRow(toRow(order));
    }

    private static Object[] toRow(Order o) {
        return new Object[]{o.getId(), o.getDate(), o.getCost(), o.getClientId(), o.getCarPlate(), o.getMechanicId()};
    }

    private Long askId(String prompt) {
        String input = JOptionPane.showInputDialog(this, prompt);
        if (input == null) return null;
        String digits = input.replaceAll("\\D", "");
        if (digits.length() != 10) {
            info("Номер паспорта должен содержать ровно 10 цифр.");
            return null;
        }
        return Long.parseLong(digits);
    }

    private void info(String message) {
        JOptionPane.showMessageDialog(this, message);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            new Main().setVisible(true);
        });
    }
}
