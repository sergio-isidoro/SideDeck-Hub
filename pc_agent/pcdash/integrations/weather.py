"""Weather from Open-Meteo (open-meteo.com: free, no account, no key). Off until a place is
set in Settings. The place is looked up once (geocoding); then the current weather and a
5-day forecast are fetched every 15 minutes. Gives sensors (weather.*) and the "weather"
info block for the weather widget."""
import logging
import time
import urllib.parse

from . import Worker, http_json

log = logging.getLogger(__name__)
GROUP = "Weather"


class WeatherWorker(Worker):
    name = "weather"
    period = 900.0

    def enabled(self):
        return bool((self.config["weather_place"] or "").strip())

    def idle(self):
        self.hub.set_info("weather", None)
        self.hub.remove("weather.")

    def _place(self):
        q = self.config["weather_place"].strip()
        geo = self.config["weather_geo"] or {}
        if geo.get("q") == q and "lat" in geo:
            return geo
        from ..i18n import lang
        url = ("https://geocoding-api.open-meteo.com/v1/search?count=1&format=json&"
               + urllib.parse.urlencode({"name": q, "language": lang()}))
        res = (http_json(url) or {}).get("results") or []
        if not res:
            raise OSError(f"lugar não encontrado: {q}")
        r = res[0]
        geo = {"q": q, "lat": r["latitude"], "lon": r["longitude"],
               "name": ", ".join(x for x in (r.get("name"), r.get("country")) if x)}
        self.config["weather_geo"] = geo
        self.config.save()
        log.info("Meteorologia: %s (%.3f, %.3f)", geo["name"], geo["lat"], geo["lon"])
        return geo

    def tick(self):
        geo = self._place()
        imperial = self.config["weather_units"] == "imperial"
        params = {"latitude": geo["lat"], "longitude": geo["lon"], "timezone": "auto", "forecast_days": 5,
                  "current": "temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,"
                             "wind_speed_10m,is_day,precipitation",
                  "daily": "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,"
                           "sunrise,sunset"}
        if imperial:
            params.update(temperature_unit="fahrenheit", wind_speed_unit="mph", precipitation_unit="inch")
        d = http_json("https://api.open-meteo.com/v1/forecast?" + urllib.parse.urlencode(params))
        cur, daily = d["current"], d["daily"]
        tu, wu = ("°F", "mph") if imperial else ("°C", "km/h")
        days = [{"date": daily["time"][i], "code": daily["weather_code"][i],
                 "max": daily["temperature_2m_max"][i], "min": daily["temperature_2m_min"][i],
                 "rain": daily["precipitation_probability_max"][i]} for i in range(len(daily["time"]))]
        info = {"place": geo["name"], "code": cur["weather_code"], "day": bool(cur.get("is_day", 1)),
                "temp": cur["temperature_2m"], "feels": cur["apparent_temperature"],
                "humidity": cur["relative_humidity_2m"], "wind": cur["wind_speed_10m"],
                "unit": tu, "wind_unit": wu, "daily": days,
                "sunrise": daily["sunrise"][0][-5:], "sunset": daily["sunset"][0][-5:], "t": int(time.time() * 1000)}
        self.hub.set_info("weather", info)
        hub = self.hub
        hub.set_value("weather.temp", cur["temperature_2m"], "w.temp", tu, "Weather", GROUP)
        hub.set_value("weather.feels", cur["apparent_temperature"], "w.feels", tu, "Weather", GROUP)
        hub.set_value("weather.humidity", cur["relative_humidity_2m"], "w.humidity", "%", "Weather", GROUP, 0, 100)
        hub.set_value("weather.wind", cur["wind_speed_10m"], "w.wind", wu, "Weather", GROUP)
        if days and days[0]["rain"] is not None:
            hub.set_value("weather.rain", days[0]["rain"], "w.rain", "%", "Weather", GROUP, 0, 100)

    def failed(self, error):
        log.info("Meteorologia indisponível: %s", error)
