package ci553.happyshop.client.customer;

import ci553.happyshop.catalogue.Order;
import ci553.happyshop.catalogue.Product;
import ci553.happyshop.storageAccess.DatabaseRW; //Interface type, not specific implementation
import ci553.happyshop.orderManagement.OrderHub;
import ci553.happyshop.utility.StorageLocation;
import ci553.happyshop.utility.ProductListFormatter;

import javafx.application.Platform;
import javafx.scene.control.Alert;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * CustomerModel handles customer-side business logic and state.
 * Updated to support search by product name (partial + case-insensitive)
 * and improved user feedback via JavaFX alerts.
 */
public class CustomerModel {
    public CustomerView cusView;
    public DatabaseRW databaseRW;

    private Product theProduct = null;                 // product found from search
    private ArrayList<Product> trolley = new ArrayList<>(); // a list of products in trolley

    // Four UI elements to be passed to CustomerView for display updates.
    private String imageName = "imageHolder.jpg";                // Image to show in product preview (Search Page)
    private String displayLaSearchResult = "No Product was searched yet"; // Label showing search result message (Search Page)
    private String displayTaTrolley = "";                                // Text area content showing current trolley items (Trolley Page)
    private String displayTaReceipt = "";                                // Text area content showing receipt after checkout (Receipt Page)

    /**
     * Displays an information alert safely on the JavaFX Application Thread.
     */
    private void showAlert(String title, String message) {
        Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(message);
            alert.showAndWait();
        });
    }

    /**
     * Search products by ID OR by Name.
     * Priority:
     * 1) If ID is provided -> search by ID (existing behaviour).
     * 2) Else if Name is provided -> search by Name (NEW).
     * 3) If neither -> show alert prompting user input.
     *
     * NOTE:
     * This implementation assumes DatabaseRW provides getAllProducts().
     * If your DatabaseRW does not have it yet, you must add it there.
     */
    void search() throws SQLException {
        String productId = cusView.tfId.getText().trim();

        // NOTE: If your CustomerView uses a different field name for product name,
        // change "tfName" to match your actual field.
        String productName = cusView.tfName.getText().trim();

        // Case 1: No input
        if (productId.isEmpty() && productName.isEmpty()) {
            theProduct = null;
            displayLaSearchResult = "Please type ProductID or Product Name";
            showAlert("Search", "Please enter a Product ID or a Product Name.");
            updateView();
            return;
        }

        // Case 2: Search by ID (keep existing behaviour)
        if (!productId.isEmpty()) {
            theProduct = databaseRW.searchByProductId(productId);

            if (theProduct != null && theProduct.getStockQuantity() > 0) {
                double unitPrice = theProduct.getUnitPrice();
                String description = theProduct.getProductDescription();
                int stock = theProduct.getStockQuantity();

                String baseInfo = String.format("Product_Id: %s\n%s,\nPrice: £%.2f", productId, description, unitPrice);
                String quantityInfo = stock < 100 ? String.format("\n%d units left.", stock) : "";
                displayLaSearchResult = baseInfo + quantityInfo;
            } else {
                theProduct = null;
                displayLaSearchResult = "No Product was found with ID " + productId;
                showAlert("Search", "No product found with ID: " + productId);
            }

            updateView();
            return;
        }

        // Case 3: Search by Name (NEW feature)
        String query = productName.toLowerCase();

        // REQUIRED: This method must exist in DatabaseRW (or its implementation).
        // If it doesn't, add it to DatabaseRW + implementation class.
        ArrayList<Product> allProducts = databaseRW.getAllProducts();

        ArrayList<Product> matches = new ArrayList<>();
        for (Product p : allProducts) {
            String desc = p.getProductDescription();
            if (desc != null
                    && desc.toLowerCase().contains(query)
                    && p.getStockQuantity() > 0) {
                matches.add(p);
            }
        }

        if (matches.isEmpty()) {
            theProduct = null;
            displayLaSearchResult = "No Product was found with Name " + productName;
            showAlert("Search", "No products found for name: " + productName);
        } else {
            // Keep compatibility with "Add to Trolley"
            // Selecting first match as the active product
            theProduct = matches.get(0);

            // Show a readable summary in the existing result label area
            StringBuilder sb = new StringBuilder();
            sb.append("Found ").append(matches.size()).append(" result(s) for '").append(productName).append("'\n\n");

            int limit = Math.min(matches.size(), 5);
            for (int i = 0; i < limit; i++) {
                Product p = matches.get(i);
                sb.append("- ")
                        .append(p.getProductId()).append(": ")
                        .append(p.getProductDescription())
                        .append(" (£").append(String.format("%.2f", p.getUnitPrice())).append(")\n");
            }

            if (matches.size() > limit) {
                sb.append("\n(Showing first ").append(limit).append(" results)");
            }

            displayLaSearchResult = sb.toString();
        }

        updateView();
    }

    void addToTrolley() {
        if (theProduct != null) {
            // Existing behaviour kept: adds selected product to trolley
            trolley.add(theProduct);
            displayTaTrolley = ProductListFormatter.buildString(trolley);
        } else {
            displayLaSearchResult = "Please search for an available product before adding it to the trolley";
            System.out.println("must search and get an available product before add to trolley");
        }

        displayTaReceipt = ""; // Clear receipt to switch back to trolleyPage (receipt shows only when not empty)
        updateView();
    }

    void checkOut() throws IOException, SQLException {
        if (!trolley.isEmpty()) {
            ArrayList<Product> groupedTrolley = groupProductsById(trolley);
            ArrayList<Product> insufficientProducts = databaseRW.purchaseStocks(groupedTrolley);

            if (insufficientProducts.isEmpty()) {
                OrderHub orderHub = OrderHub.getOrderHub();
                Order theOrder = orderHub.newOrder(trolley);
                trolley.clear();
                displayTaTrolley = "";
                displayTaReceipt = String.format(
                        "Order_ID: %s\nOrdered_Date_Time: %s\n%s",
                        theOrder.getOrderId(),
                        theOrder.getOrderedDateTime(),
                        ProductListFormatter.buildString(theOrder.getProductList())
                );
                System.out.println(displayTaReceipt);
            } else {
                StringBuilder errorMsg = new StringBuilder();
                for (Product p : insufficientProducts) {
                    errorMsg.append("\u2022 ").append(p.getProductId()).append(", ")
                            .append(p.getProductDescription()).append(" (Only ")
                            .append(p.getStockQuantity()).append(" available, ")
                            .append(p.getOrderedQuantity()).append(" requested)\n");
                }
                theProduct = null;

                // Existing TODO remains (as supplied in coursework)
                displayLaSearchResult = "Checkout failed due to insufficient stock for the following products:\n" + errorMsg;
                System.out.println("stock is not enough");
            }
        } else {
            displayTaTrolley = "Your trolley is empty";
            System.out.println("Your trolley is empty");
        }
        updateView();
    }

    /**
     * Groups products by their productId to optimize database queries and updates.
     */
    private ArrayList<Product> groupProductsById(ArrayList<Product> proList) {
        Map<String, Product> grouped = new HashMap<>();
        for (Product p : proList) {
            String id = p.getProductId();
            if (grouped.containsKey(id)) {
                Product existing = grouped.get(id);
                existing.setOrderedQuantity(existing.getOrderedQuantity() + p.getOrderedQuantity());
            } else {
                grouped.put(id, new Product(p.getProductId(), p.getProductDescription(),
                        p.getProductImageName(), p.getUnitPrice(), p.getStockQuantity()));
            }
        }
        return new ArrayList<>(grouped.values());
    }

    void cancel() {
        trolley.clear();
        displayTaTrolley = "";
        updateView();
    }

    void closeReceipt() {
        displayTaReceipt = "";
    }

    void updateView() {
        if (theProduct != null) {
            imageName = theProduct.getProductImageName();
            String relativeImageUrl = StorageLocation.imageFolder + imageName;
            Path imageFullPath = Paths.get(relativeImageUrl).toAbsolutePath();
            imageName = imageFullPath.toUri().toString();
            System.out.println("Image absolute path: " + imageFullPath);
        } else {
            imageName = "imageHolder.jpg";
        }
        cusView.update(imageName, displayLaSearchResult, displayTaTrolley, displayTaReceipt);
    }

    // for test only
    public ArrayList<Product> getTrolley() {
        return trolley;
    }
}
