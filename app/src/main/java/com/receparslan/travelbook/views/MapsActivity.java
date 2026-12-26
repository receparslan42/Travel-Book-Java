package com.receparslan.travelbook.views;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.Lifecycle;
import androidx.room.Room;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationListener;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.material.snackbar.Snackbar;
import com.receparslan.travelbook.R;
import com.receparslan.travelbook.databinding.ActivityMapsBinding;
import com.receparslan.travelbook.model.Location;
import com.receparslan.travelbook.roomDB.AppDatabase;
import com.receparslan.travelbook.roomDB.LocationDAO;

import java.util.Objects;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

public class MapsActivity extends FragmentActivity implements OnMapReadyCallback {

    // Keys for keeping the selected location when the activity is recreated
    private static final String KEY_LATITUDE = "latitude";
    private static final String KEY_LONGITUDE = "longitude";

    // An approximate location is accepted as well as a precise one
    private static final String[] LOCATION_PERMISSIONS = {android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION};

    // Composite disposable for disposing observables
    private final CompositeDisposable compositeDisposable = new CompositeDisposable();
    private GoogleMap mMap;
    private ActivityMapsBinding binding;
    // Location database access object
    private LocationDAO locationDAO;
    // Fused location provider client for updating location
    private FusedLocationProviderClient fusedLocationProviderClient;
    // Location objects for old and new locations
    private Location oldLocation;
    private Location newLocation;
    // Marker options for the map
    private MarkerOptions markerOptions;
    private String info; // Info for old or new location
    private LatLng userPosition; // Last known position of the user
    // Move the camera to the user's location once, unless there is a marker on the map
    private final LocationListener locationListener = location -> {
        boolean firstLocation = userPosition == null;
        userPosition = new LatLng(location.getLatitude(), location.getLongitude());
        if (firstLocation && markerOptions == null)
            mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(userPosition, 15));
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The theme is always light, so keep the system bar icons dark
        SystemBarStyle barStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT);
        EdgeToEdge.enable(this, barStyle, barStyle);

        // View binding
        binding = ActivityMapsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Keep the content clear of the system bars, the display cutout and the keyboard
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        // Obtain the SupportMapFragment and get notified when the map is ready to be used.
        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager().findFragmentById(R.id.map);
        Objects.requireNonNull(mapFragment).getMapAsync(this);

        // Get the info from intent for old or new location
        info = getIntent().getStringExtra("info");

        // Room database initialization
        AppDatabase db = Room.databaseBuilder(getApplicationContext(), AppDatabase.class, "locations").build();
        locationDAO = db.locationDAO();

        // Fused location provider client initialization
        fusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(this);

        // Check if the activity is started for old or new location
        if (info.equals("old")) {
            // If the activity is started for old location, show the old location on the map
            binding.nameTextView.setVisibility(View.VISIBLE);
            binding.deleteButton.setVisibility(View.VISIBLE);
            binding.saveButton.setVisibility(View.GONE);
            binding.nameEditText.setVisibility(View.GONE);

            // Get the old location from the database
            compositeDisposable.add(locationDAO.getLocationById(getIntent().getIntExtra("locationID", 0))
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(location -> {
                        oldLocation = location;
                        binding.nameTextView.setText(oldLocation.getName());
                        showOldLocation();
                    }, throwable -> Toast.makeText(this, "Could not load the location!", Toast.LENGTH_SHORT).show()));
        } else {
            // If the activity is started for new location, show the map and allow the user to select a location
            binding.nameTextView.setVisibility(View.GONE);
            binding.deleteButton.setVisibility(View.GONE);
            binding.saveButton.setVisibility(View.VISIBLE);
            binding.nameEditText.setVisibility(View.VISIBLE);

            // Restore the selected location after the activity is recreated
            if (savedInstanceState != null && savedInstanceState.containsKey(KEY_LATITUDE))
                selectLocation(new LatLng(savedInstanceState.getDouble(KEY_LATITUDE), savedInstanceState.getDouble(KEY_LONGITUDE)));
        }
    }

    // Start the location updates again when the activity is visible
    @Override
    protected void onStart() {
        super.onStart();
        startLocationUpdates();
    }

    // Stop the location updates when the activity is not visible
    @Override
    protected void onStop() {
        super.onStop();
        fusedLocationProviderClient.removeLocationUpdates(locationListener);
    }

    // Keep the selected location when the activity is recreated
    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (newLocation != null) {
            outState.putDouble(KEY_LATITUDE, newLocation.getLatitude());
            outState.putDouble(KEY_LONGITUDE, newLocation.getLongitude());
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;

        // Use the button in the layout instead of the map's own location button
        mMap.getUiSettings().setMyLocationButtonEnabled(false);
        binding.myLocationButton.setOnClickListener(view -> {
            if (userPosition == null)
                Toast.makeText(this, "Location is not available yet!", Toast.LENGTH_SHORT).show();
            else
                mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(userPosition, 15));
        });

        checkPermission(); // Check location permission

        // Check if the activity is started for old or new location and set the map accordingly
        if (info.equals("old")) {
            showOldLocation();
        } else {
            // Show the selected location again if the activity was recreated
            if (markerOptions != null)
                mMap.addMarker(markerOptions);

            // Set the on long click listener for the map to select a new location
            mMap.setOnMapLongClickListener(latLng -> {
                selectLocation(latLng);
                mMap.clear();
                mMap.addMarker(markerOptions);
            });

            // Set the on click listener for the save button
            binding.saveButton.setOnClickListener(view -> {
                // Check if the new location is selected
                if (newLocation == null) {
                    Toast.makeText(this, "Please select a location!", Toast.LENGTH_SHORT).show();
                } else {
                    String locationName = binding.nameEditText.getText().toString(); // Get the location name from the edit text

                    // Check if the location name is empty
                    if (locationName.isEmpty()) {
                        Toast.makeText(this, "Please enter a name!", Toast.LENGTH_SHORT).show();
                    } else {
                        newLocation.setName(locationName); // Set the location name
                        binding.saveButton.setEnabled(false); // Prevent saving the same location twice

                        // Insert the new location to the database
                        compositeDisposable.add(locationDAO.insertLocation(newLocation)
                                .subscribeOn(Schedulers.io())
                                .observeOn(AndroidSchedulers.mainThread())
                                .subscribe(() -> {
                                    Intent intent = new Intent(MapsActivity.this, MainActivity.class);
                                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                                    startActivity(intent);
                                }, throwable -> {
                                    binding.saveButton.setEnabled(true);
                                    Toast.makeText(this, "Could not save the location!", Toast.LENGTH_SHORT).show();
                                }));
                    }
                }
            });
        }
    }

    // Keep the given position as the new location
    private void selectLocation(LatLng latLng) {
        markerOptions = new MarkerOptions().position(latLng);

        newLocation = new Location();
        newLocation.setLatitude(latLng.latitude);
        newLocation.setLongitude(latLng.longitude);
    }

    // Show the old location once both the map and the location are ready
    private void showOldLocation() {
        if (mMap == null || oldLocation == null)
            return;

        // Show the old location on the map with a marker
        mMap.clear();
        markerOptions = new MarkerOptions().position(new LatLng(oldLocation.getLatitude(), oldLocation.getLongitude())).title(oldLocation.getName());
        mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(markerOptions.getPosition(), 15));
        mMap.addMarker(markerOptions);

        // Set the on click listeners for the move camera to the old location
        binding.nameTextView.setOnClickListener(view -> mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(markerOptions.getPosition(), 15)));

        // Set the on click listener for the delete button
        binding.deleteButton.setOnClickListener(view -> {
            binding.deleteButton.setEnabled(false); // Prevent opening the dialog twice

            // Show an alert dialog for the delete confirmation
            AlertDialog.Builder builder = new AlertDialog.Builder(MapsActivity.this);
            builder.setTitle("Delete Location");
            builder.setMessage("Are you sure you want to delete this location?");
            builder.setPositiveButton("Yes", (dialogInterface, i) -> compositeDisposable.add(locationDAO.deleteLocation(oldLocation)
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(() -> {
                        // If the location is deleted, go back to the home screen
                        Intent intent = new Intent(MapsActivity.this, MainActivity.class);
                        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        startActivity(intent);
                    }, throwable -> {
                        binding.deleteButton.setEnabled(true);
                        Toast.makeText(this, "Could not delete the location!", Toast.LENGTH_SHORT).show();
                    })));
            builder.setNegativeButton("No", (dialogInterface, i) -> binding.deleteButton.setEnabled(true));
            builder.setOnCancelListener(dialogInterface -> binding.deleteButton.setEnabled(true));
            builder.show();
        });
    }

    // Check location permission
    public void checkPermission() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            // Permission is granted and show the user's location on the map, onStart does it if the activity is not visible
            if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
                startLocationUpdates();
        } else if (ActivityCompat.shouldShowRequestPermissionRationale(this, android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            // Permission is denied
            Snackbar.make(binding.getRoot(), "Permission needed for location!", Snackbar.LENGTH_INDEFINITE)
                    .setAction("Give Permission", v -> locationPermissionRequest.launch(LOCATION_PERMISSIONS))
                    .show();
        } else {
            // Permission is denied and never asked before
            locationPermissionRequest.launch(LOCATION_PERMISSIONS);
        }
    }

    // Show the user's location if the map is ready and a precise or approximate location is allowed
    private void startLocationUpdates() {
        if (mMap == null || ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            return;

        mMap.setMyLocationEnabled(true);
        binding.myLocationButton.setVisibility(View.VISIBLE);
        // Keep the map toolbar, shown when a marker is tapped, to the left of the location button (56dp)
        mMap.setPadding(0, 0, Math.round(56 * getResources().getDisplayMetrics().density), 0);
        fusedLocationProviderClient.requestLocationUpdates(new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build(), locationListener, getMainLooper());
    }

    // Dispose the composite disposable on activity destroy
    @Override
    protected void onDestroy() {
        super.onDestroy();
        compositeDisposable.clear();
    }

    public final ActivityResultLauncher<String[]> locationPermissionRequest = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), results -> {
        // Callback for the permission request result, an approximate location is enough
        if (results.containsValue(true)) {
            // Location access granted by the user and show the user's location
            startLocationUpdates();
        } else {
            // No location access granted by the user and show a toast message
            Toast.makeText(this, "Permission needed for location!", Toast.LENGTH_SHORT).show();
        }
    });
}
